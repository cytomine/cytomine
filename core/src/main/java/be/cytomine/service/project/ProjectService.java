package be.cytomine.service.project;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Accumulators;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import jakarta.persistence.TupleElement;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.time.DateUtils;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.cytomine.common.exceptions.AlreadyExistException;
import org.cytomine.common.exceptions.ForbiddenException;
import org.cytomine.common.exceptions.WrongArgumentException;
import org.cytomine.common.repository.model.command.payload.response.UserResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.acls.domain.BasePermission;
import org.springframework.stereotype.Service;

import be.cytomine.domain.CytomineDomain;
import be.cytomine.domain.command.AddCommand;
import be.cytomine.domain.command.Command;
import be.cytomine.domain.command.CommandHistory;
import be.cytomine.domain.command.DeleteCommand;
import be.cytomine.domain.command.EditCommand;
import be.cytomine.domain.command.Transaction;
import be.cytomine.domain.ontology.AnnotationTerm;
import be.cytomine.domain.ontology.Ontology;
import be.cytomine.domain.project.Project;
import be.cytomine.domain.project.ProjectRepresentativeUser;
import be.cytomine.domain.security.User;
import be.cytomine.dto.DatedCytomineDomain;
import be.cytomine.dto.NamedCytomineDomain;
import be.cytomine.dto.ProjectBounds;
import be.cytomine.exceptions.AlreadyExistException;
import be.cytomine.exceptions.ForbiddenException;
import be.cytomine.exceptions.ObjectNotFoundException;
import be.cytomine.exceptions.WrongArgumentException;
import be.cytomine.repository.command.CommandHistoryRepository;
import be.cytomine.repository.command.CommandRepository;
import be.cytomine.repository.command.RedoStackItemRepository;
import be.cytomine.repository.command.UndoStackItemRepository;
import be.cytomine.repository.image.ImageInstanceRepository;
import be.cytomine.repository.ontology.AnnotationDomainRepository;
import be.cytomine.repository.project.ProjectRepository;
import be.cytomine.repository.project.ProjectRepresentativeUserRepository;
import be.cytomine.repository.security.UserRepository;
import be.cytomine.service.CurrentRoleService;
import be.cytomine.service.CurrentUserService;
import be.cytomine.service.MeiliSearchService;
import be.cytomine.service.ModelService;
import be.cytomine.service.PermissionService;
import be.cytomine.service.UrlApi;
import be.cytomine.service.image.ImageInstanceService;
import be.cytomine.service.ontology.AnnotationTermService;
import be.cytomine.service.ontology.ReviewedAnnotationService;
import be.cytomine.service.search.ProjectSearchExtension;
import be.cytomine.service.search.RetrievalService;
import be.cytomine.service.security.IamProjectMembershipService;
import be.cytomine.service.security.SecurityACLService;
import be.cytomine.service.security.UserService;
import be.cytomine.service.utils.TaskService;
import be.cytomine.utils.CommandResponse;
import be.cytomine.utils.JsonObject;
import be.cytomine.utils.PageUtils;
import be.cytomine.utils.SQLUtils;
import be.cytomine.utils.Task;
import be.cytomine.utils.filters.SQLSearchParameter;
import be.cytomine.utils.filters.SearchParameterEntry;
import be.cytomine.utils.filters.SearchParameterProcessed;

import static com.mongodb.client.model.Aggregates.group;
import static com.mongodb.client.model.Aggregates.limit;
import static com.mongodb.client.model.Aggregates.match;
import static com.mongodb.client.model.Aggregates.sort;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.gte;
import static com.mongodb.client.model.Sorts.descending;
import static org.springframework.security.acls.domain.BasePermission.ADMINISTRATION;
import static org.springframework.security.acls.domain.BasePermission.READ;
import static org.springframework.security.acls.domain.BasePermission.WRITE;

@Slf4j
@RequiredArgsConstructor
@Service
@Transactional
public class ProjectService extends ModelService {

    private final CommandHistoryRepository commandHistoryRepository;

    private final CurrentUserService currentUserService;

    private final ProjectMemberService projectMemberService;

    private final ProjectRepository projectRepository;

    private final SecurityACLService securityACLService;

    private final TaskService taskService;

    private final UserRepository userRepository;

    private final UserService userService;

    private final AnnotationTermService annotationTermService;

    private final ReviewedAnnotationService reviewedAnnotationService;

    private final PermissionService permissionService;

    private final ProjectRepresentativeUserService projectRepresentativeUserService;

    private final AnnotationDomainRepository annotationDomainRepository;

    private final ImageInstanceRepository imageInstanceRepository;

    private final CommandRepository commandRepository;

    private final ImageInstanceService imageInstanceService;

    private final UndoStackItemRepository undoStackItemRepository;

    private final RedoStackItemRepository redoStackItemRepository;

    private final MongoClient mongoClient;

    private final CurrentRoleService currentRoleService;

    private final ProjectRepresentativeUserRepository projectRepresentativeUserRepository;

    private final RetrievalService retrievalService;

    private final MeiliSearchService meiliSearchService;

    private final UrlApi urlApi;

    private final IamProjectMembershipService iamProjectMembershipService;

    @Value("${spring.data.mongodb.database}")
    private String mongoDatabaseName;

    public Project get(Long id) {
        return find(id).orElse(null);
    }

    public Optional<Project> find(Long id) {
        Optional<Project> project = projectRepository.findById(id);
        project.ifPresent(value -> securityACLService.check(value, READ));
        return project;
    }

    public List<Project> readMany(Collection<Long> ids) {
        List<Project> projects = projectRepository.findAllById(ids);
        for (Project project : projects) {
            securityACLService.check(project, READ);
        }
        return projects;
    }

    /**
     * Mint the LTI join token of a project (or return the existing one). The token is what a deep-linking
     * content item carries in its {@code custom} claim (cytomine_join_token) so students launching the item
     * get added to the project as contributors. A new token is only minted when the project has none, so the
     * same token is reused across course runs until explicitly revoked with {@link #revokeJoinToken(Long)}.
     * Requires ADMINISTRATION on the project.
     */
    public JsonObject mintOrReuseJoinToken(Long projectId) {
        Project project = findProjectForAdministration(projectId);
        if (project.getJoinToken() == null || project.getJoinToken().isBlank()) {
            project.setJoinToken(UUID.randomUUID().toString());
            projectRepository.save(project);
        }
        return JsonObject.of("id", project.getId(), "joinToken", project.getJoinToken());
    }

    /**
     * Revoke the LTI join token of a project. Existing course items keep working only in the sense that
     * students already added to the project keep their membership; new students carrying the old token are no
     * longer granted access. Requires ADMINISTRATION on the project.
     */
    public JsonObject revokeJoinToken(Long projectId) {
        Project project = findProjectForAdministration(projectId);
        if (project.getJoinToken() != null) {
            project.setJoinToken(null);
            projectRepository.save(project);
        }
        return JsonObject.of("id", project.getId(), "revoked", true);
    }

    private Project findProjectForAdministration(Long projectId) {
        Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new ObjectNotFoundException("Project", projectId));
        securityACLService.check(project, ADMINISTRATION);
        return project;
    }

    public ProjectBounds computeBounds(Boolean withMembersCount) {
        UserResponse user = currentUserService.getCurrentUser();
        if (currentRoleService.isAdminByNow(user)) {
            //if user is admin, we print all available project
            user = null;
        } else {
            securityACLService.checkGuest(user);
        }
        ProjectSearchExtension projectSearchExtension = new ProjectSearchExtension();
        projectSearchExtension.setWithMembersCount(withMembersCount);

        Page<JsonObject> results = this.list(
            user,
            projectSearchExtension,
            new ArrayList<>(),
            "created",
            "desc",
            0L,
            0L
        );
        ProjectBounds projectBounds = new ProjectBounds();
        results.forEach(projectBounds::submit);
        return projectBounds;
    }

    /**
     * List last project opened by user If the user has less than "max" project opened, add last created project to
     * complete list
     */
    public List<Map<String, Object>> listLastOpened(User user, Long max) {
        securityACLService.checkIsSameUser(user, currentUserService.getCurrentUser());
        if (max == null || max == 0L) {
            max = 5L;
        }
        List<Bson> requests = new ArrayList<>();
        requests.add(match(eq("user", user.getId())));
        requests.add(group("$project", Accumulators.max("date", "$created")));
        requests.add(sort(descending("date")));
        requests.add(limit(max.intValue()));

        MongoCollection<Document> persistentImageConsultation = mongoClient.getDatabase(mongoDatabaseName)
            .getCollection("persistentProjectConnection");

        List<Document> results = persistentImageConsultation.aggregate(requests)
            .into(new ArrayList<>());

        List<Map<String, Object>> data = results.stream()
            .map(x -> JsonObject.of("id", x.get("_id"), "date", x.get("date"), "opened", true))
            .collect(Collectors.toList());

        if (data.size() < max) {
            //user has open less than max project, so we add last created project
            List<DatedCytomineDomain> unopened = data.isEmpty()
                ? projectRepository.listLastCreated()
                : projectRepository.listLastCreated(data.stream()
                .map(x -> (Long) x.get("id"))
                .collect(Collectors.toList()));
            for (DatedCytomineDomain datedCytomineDomain : unopened) {
                data.add(JsonObject.of(
                    "id", datedCytomineDomain.getId(),
                    "date", datedCytomineDomain.getDate(),
                    "opened", false
                ));
            }

        }
        data.sort(Comparator.comparing(o -> ((Map<String, Object>) o).get("date") != null
            ? (Date) ((Map<String, Object>) o).get("date")
            : new Date(0)).reversed());

        data = data.subList(0, Math.min(data.size(), max.intValue()));
        return data;
    }

    public List<Project> listForCurrentUser() {
        return projectRepository.findAllProjectForUser(currentUserService.getCurrentUsername());
    }

    public Page<JsonObject> list(
        UserResponse user,
        ProjectSearchExtension projectSearchExtension,
        List<SearchParameterEntry> searchParameters,
        String sortColumn,
        String sortDirection,
        Long max,
        Long offset
    ) {
        if (user == null) {
            securityACLService.checkAdmin(currentUserService.getCurrentUser());
        } else {
            securityACLService.checkGuest(user);
        }

        for (SearchParameterEntry parameter : searchParameters) {
            if (parameter.getProperty().equals("numberOfImages")) {
                parameter.setProperty("countImages");
            }
            if (parameter.getProperty().equals("numberOfJobAnnotations")) {
                parameter.setProperty("countJobAnnotations");
            }
            if (parameter.getProperty().equals("numberOfReviewedAnnotations")) {
                parameter.setProperty("countReviewedAnnotations");
            }
            if (parameter.getProperty().equals("numberOfAnnotations")) {
                parameter.setProperty("countAnnotations");
            }
            if (parameter.getProperty().equals("ontology")) {
                parameter.setProperty("ontology_id");
            }
        }
        if (sortColumn.equals("lastActivity") && !projectSearchExtension.isWithLastActivity()) {
            throw new WrongArgumentException("Cannot sort on lastActivity without argument withLastActivity");
        }
        if (sortColumn.equals("membersCount") && !projectSearchExtension.isWithMembersCount()) {
            throw new WrongArgumentException("Cannot sort on membersCount without argument withMembersCount");
        }

        log.debug("searchParameters:");
        searchParameters.stream().map(SearchParameterEntry::toString).forEach(log::debug);

        List<SearchParameterEntry>
            validParameters
            = SQLSearchParameter.getDomainAssociatedSearchParameters(
            Project.class,
            searchParameters,
            getEntityManager()
        );

        log.debug("validParameters:");
        validParameters.stream().map(SearchParameterEntry::toString).forEach(log::debug);

        validParameters.forEach(searchParameterEntry -> searchParameterEntry.setProperty("p."
            + searchParameterEntry.getProperty()));

        for (SearchParameterEntry parameter : searchParameters) {
            String property;
            switch (parameter.getProperty()) {
                case "ontology_id":
                    property = "ontology.id";
                    parameter.setValue(SQLSearchParameter.convertSearchParameter(
                        Long.class,
                        parameter.getValue(),
                        getEntityManager()
                    ));
                    validParameters.add(new SearchParameterEntry(
                        property,
                        parameter.getOperation(),
                        parameter.getValue()
                    ));
                    break;
                case "membersCount":
                    property = "members.member_count";
                    parameter.setValue(SQLSearchParameter.convertSearchParameter(
                        Long.class,
                        parameter.getValue(),
                        getEntityManager()
                    ));
                    validParameters.add(new SearchParameterEntry(
                        property,
                        parameter.getOperation(),
                        parameter.getValue()
                    ));
                    break;
                case "tag":
                    property = "t.tag_id";
                    parameter.setValue(SQLSearchParameter.convertSearchParameter(
                        Long.class,
                        parameter.getValue(),
                        getEntityManager()
                    ));
                    validParameters.add(new SearchParameterEntry(
                        property,
                        parameter.getOperation(),
                        parameter.getValue()
                    ));
                    break;
                default:
                    continue;
            }
        }

        SearchParameterProcessed sqlSearchConditions = SQLSearchParameter.searchParametersToSQLConstraints(
            validParameters);
        log.debug("sqlSearchConditions:");
        sqlSearchConditions.getData().stream().map(SearchParameterEntry::toString).forEach(log::debug);
        log.debug("sqlSearchConditions.params:");
        sqlSearchConditions.getSqlParameters().entrySet().stream().map(Object::toString).forEach(log::debug);

        String project = sqlSearchConditions.getData()
            .stream()
            .filter(x -> x.getProperty().startsWith("p."))
            .map(SearchParameterEntry::getSql)
            .collect(Collectors.joining(" AND "));
        String ontology = sqlSearchConditions.getData()
            .stream()
            .filter(x -> x.getProperty().startsWith("ontology."))
            .map(SearchParameterEntry::getSql)
            .collect(Collectors.joining(" AND "));
        String members = sqlSearchConditions.getData()
            .stream()
            .filter(x -> x.getProperty().startsWith("members."))
            .map(SearchParameterEntry::getSql)
            .collect(Collectors.joining(" AND "));
        String tags = sqlSearchConditions.getData()
            .stream()
            .filter(x -> x.getProperty().startsWith("t."))
            .map(SearchParameterEntry::getSql)
            .collect(Collectors.joining(" AND "));

        if (!members.isBlank() && !projectSearchExtension.isWithMembersCount()) {
            throw new WrongArgumentException("Cannot search on members attributes without argument withMembersCount");
        }

        String select;
        String from;
        String where;
        String search;

        if (user != null) {
            select = "SELECT DISTINCT p.* ";
            from = "FROM project p "
                + "JOIN acl_object_identity as aclObjectId ON aclObjectId.object_id_identity = p.id "
                + "JOIN acl_entry as aclEntry ON aclEntry.acl_object_identity = aclObjectId.id "
                + "JOIN acl_sid as aclSid ON aclEntry.sid = aclSid.id ";
            where = "WHERE aclSid.sid like '" + user.username() + "' ";
        } else {
            select = "SELECT DISTINCT(p.id) as distinctId, p.* ";
            from = "FROM project p ";
            where = "WHERE true ";
        }
        select += ", ontology.name as ontology_name, ontology.id as ontology ";
        from += "LEFT OUTER JOIN ontology ON p.ontology_id = ontology.id ";

        search = "";
        if (!project.isBlank()) {
            search += " AND ";
            search += project;
        }

        if (!ontology.isBlank()) {
            search += " AND ";
            search += ontology;
        }

        if (!tags.isBlank()) {
            from += "LEFT OUTER JOIN tag_domain_association t ON p.id = t.domain_id "
                + "AND t.domain_class_name = 'be.cytomine.domain.project.Project' ";
            search += " AND ";
            search += tags;
        }

        if (projectSearchExtension.isWithLastActivity()) {
            select += ", activities.max_date ";
            from += "LEFT OUTER JOIN "
                + "( SELECT  project_id, MAX(created) max_date "
                + "  FROM command_history "
                + "  GROUP BY project_id "
                + ") activities ON p.id = activities.project_id ";
        }
        if (projectSearchExtension.isWithMembersCount()) {
            select += ", members.member_count ";
            from += "LEFT OUTER JOIN "
                + "(SELECT aclObjectId.object_id_identity as project_id, COUNT(DISTINCT secUser.id) as member_count "
                + "FROM acl_object_identity as aclObjectId, acl_entry as aclEntry, "
                + "acl_sid as aclSid, sec_user as secUser "
                + "WHERE aclEntry.acl_object_identity = aclObjectId.id "
                + "and aclEntry.sid = aclSid.id and aclSid.sid = secUser.username "
                + "GROUP BY aclObjectId.object_id_identity "
                + ") members ON p.id = members.project_id ";

            if (!members.isBlank()) {
                search += " AND ";
                search += members;
            }
        }
        if (projectSearchExtension.isWithDescription()) {
            select += ", d.data as description ";
            from += "LEFT OUTER JOIN description d ON d.domain_ident = p.id ";
        }
        if (projectSearchExtension.isWithCurrentUserRoles()) {
            // cannot use user param because it is set to null if user connected as admin
            UserResponse currentUser = currentUserService.getCurrentUser();
            select += ", (admin_project.id IS NOT NULL) AS is_admin, (repr.id IS NOT NULL) AS is_representative ";
            from += "LEFT OUTER JOIN admin_project "
                + "ON admin_project.id = p.id AND admin_project.user_id = " + currentUser.id() + " "
                + "LEFT OUTER JOIN project_representative_user repr "
                + "ON repr.project_id = p.id AND repr.user_id = " + currentUser.id() + " ";

            SearchParameterEntry searchedRole = searchParameters.stream()
                .filter(x -> x.getProperty().equals("currentUserRole"))
                .findFirst()
                .orElse(null);
            if (searchedRole != null) {
                List<String> value = (searchedRole.getValue() instanceof String
                    ? List.of((String) searchedRole.getValue())
                    : ((List) searchedRole.getValue()));
                if (value.contains("manager") && value.contains("contributor")) {
                    // nothing because null or not null
                } else if (value.contains("manager")) {
                    search += " AND admin_project.id IS NOT NULL  ";
                } else if (value.contains("contributor")) {
                    search += " AND admin_project.id IS NULL  ";
                }
            }

        }

        switch (sortColumn) {
            case "currentUserRole":
                if (projectSearchExtension.isWithCurrentUserRoles()) {
                    sortColumn = "is_representative "
                        + ((sortDirection.equals("desc")) ? " DESC " : " ASC ")
                        + ", is_admin";
                }
                break;
            case "membersCount":
                if (projectSearchExtension.isWithMembersCount()) {
                    sortColumn = "members.member_count";
                }
                break;
            case "lastActivity":
                if (projectSearchExtension.isWithLastActivity()) {
                    sortColumn = "activities.max_date";
                }
                break;
            case "name":
            case "numberOfImages":
            case "numberOfAnnotations":
            case "numberOfJobAnnotations":
            case "numberOfReviewedAnnotations":
                String regex = "([a-z])([A-Z]+)";
                String replacement = "$1_$2";
                sortColumn = "p." + sortColumn.replaceAll("numberOf", "count")
                    .replaceAll(regex, replacement)
                    .toLowerCase();
                break;
            default:
                break;
        }

        String sort = " ORDER BY " + sortColumn;
        sort += (sortDirection.equals("desc")) ? " DESC " : " ASC ";
        sort += (sortDirection.equals("desc")) ? " NULLS LAST " : " NULLS FIRST ";

        String request = select + from + where + search + sort;

        if (max > 0) {
            request += " LIMIT " + max;
        }
        if (offset > 0) {
            request += " OFFSET " + offset;
        }

        log.debug(request);
        Query query = getEntityManager().createNativeQuery(request, Tuple.class);
        Map<String, Object> mapParams = sqlSearchConditions.getSqlParameters();
        for (Map.Entry<String, Object> entry : mapParams.entrySet()) {
            query.setParameter(entry.getKey(), entry.getValue());
        }
        List<Tuple> resultList = query.getResultList();
        List<JsonObject> results = new ArrayList<>();
        for (Tuple rowResult : resultList) {
            JsonObject result = new JsonObject();
            for (TupleElement<?> element : rowResult.getElements()) {
                Object value = rowResult.get(element.getAlias());
                if (value instanceof BigInteger) {
                    value = ((BigInteger) value).longValue();
                }
                String alias = SQLUtils.toCamelCase(element.getAlias());
                result.put(alias, value);
            }
            result.computeIfPresent("created", (k, v) -> ((Date) v).getTime());
            result.computeIfPresent("updated", (k, v) -> ((Date) v).getTime());
            Ontology eagerOntology = new Ontology();
            eagerOntology.setId((Long) result.get("ontology"));
            eagerOntology.setName((String) result.get("ontologyName"));
            result.put("ontology", eagerOntology);
            JsonObject object = Project.getDataFromDomain(new Project().buildDomainFromJson(
                result,
                getEntityManager()
            ));
            object.put("numberOfImages", result.get("countImages"));
            object.put("numberOfAnnotations", result.get("countAnnotations"));
            object.put("numberOfJobAnnotations", result.get("countJobAnnotations"));
            object.put("numberOfReviewedAnnotations", result.get("countReviewedAnnotations"));

            if (projectSearchExtension.isWithLastActivity()) {
                object.put("lastActivity", result.get("maxDate"));
            }
            if (projectSearchExtension.isWithMembersCount()) {
                object.put("membersCount", result.get("memberCount") == null ? 0 : result.get("memberCount"));
            }
            if (projectSearchExtension.isWithDescription()) {
                object.put("description", result.get("description") == null ? "" : result.get("description"));
            }
            if (projectSearchExtension.isWithCurrentUserRoles()) {
                object.put(
                    "currentUserRoles",
                    JsonObject.of("admin", result.get("isAdmin"), "representative", result.get("isRepresentative"))
                );
            }
            results.add(object);
        }
        request = "SELECT COUNT(DISTINCT p.id) " + from + where + search;
        query = getEntityManager().createNativeQuery(request);
        for (Map.Entry<String, Object> entry : mapParams.entrySet()) {
            query.setParameter(entry.getKey(), entry.getValue());
        }
        long count = (Long) query.getResultList().get(0);
        Page<JsonObject> page = PageUtils.buildPageFromPageResults(results, max, offset, count);
        return page;

    }

    public List<JsonObject> findCommandHistory(
        List<Project> projects, Long user, Long max, Long offset,
        Boolean fullData, Long startDate, Long endDate
    ) {

        if (max == 0) {
            max = Long.MAX_VALUE;
        }

        if (projects != null && projects.isEmpty()) {
            return new ArrayList<>();
        }

        String select = "SELECT ch.id as id, ch.created as created, ch.message as message, "
            + "ch.prefix_action as prefixAction, ch.user_id as user, ch.project_id as project ";
        String from = "FROM command_history ch ";
        String where = "WHERE true "
            + (projects != null ? "AND ch.project_id IN (" + projects.stream()
            .map(x -> x.getId().toString())
            .collect(Collectors.joining(",")) + ") " : " ")
            + (user != null ? "AND ch.user_id =  " + user + " " : " ")
            + (startDate != null ? "AND ch.created > '" + new Date(startDate) + "' " : "")
            + (endDate != null ? "AND ch.created < '" + new Date(endDate) + "' " : "");
        String orderBy = "ORDER BY ch.created desc LIMIT " + max + " OFFSET " + offset;

        if (fullData) {
            select += ", c.data as data,c.service_name as serviceName, "
                + "c.class as className, c.action_message as actionMessage, u.username as username ";
            from += "LEFT JOIN command c ON ch.command_id = c.id "
                + "LEFT JOIN sec_user u ON u.id = ch.user_id ";
        }

        List<JsonObject> data = new ArrayList<>();
        Long start = System.currentTimeMillis();

        Query nativeQuery = getEntityManager().createNativeQuery(select + from + where + orderBy, Tuple.class);
        List<Tuple> resultList = nativeQuery.getResultList();
        for (Tuple tuple : resultList) {
            if (data.isEmpty()) {
                start = System.currentTimeMillis();
            }
            JsonObject jsonObject = JsonObject.of(
                "id", tuple.get("id"),
                "created", tuple.get("created"),
                "message", tuple.get("message"),
                "prefix", tuple.get("prefixAction"),
                "prefixAction", tuple.get("prefixAction"),
                "user", tuple.get("user"),
                "project", tuple.get("project")
            );

            if (fullData) {
                jsonObject.put("data", tuple.get("data"));
                jsonObject.put("serviceName", tuple.get("serviceName"));
                jsonObject.put("className", tuple.get("className"));
                jsonObject.put("action", tuple.get("actionMessage") + " by " + tuple.get("username"));
            }
            data.add(jsonObject);
        }
        return data;
    }

    public List<Project> listByOntology(Long ontologyId) {
        if (currentRoleService.isAdminByNow(currentUserService.getCurrentUser())) {
            return projectRepository.findAllByOntologyId(ontologyId);
        }
        return projectRepository.findAllProjectForUserByOntology(currentUserService.getCurrentUsername(), ontologyId);
    }

    public List<CommandHistory> lastAction(Project project, int max) {
        securityACLService.check(project, READ);
        return commandHistoryRepository.findAllByProject(
            project,
            PageRequest.of(0, max, Sort.by("created").descending())
        );
    }

    public List<NamedCytomineDomain> listByCreatorId(long userId) {
        securityACLService.checkIsSameUser(userId, currentUserService.getCurrentUser());
        return projectRepository.listByCreator(userId);
    }

    public List<NamedCytomineDomain> listByAdminId(long userId) {
        securityACLService.checkIsSameUser(userId, currentUserService.getCurrentUser());
        return projectRepository.listByAdmin(userId);
    }

    public List<NamedCytomineDomain> listByUserId(long userId) {
        securityACLService.checkIsSameUser(userId, currentUserService.getCurrentUser());
        return projectRepository.listByUser(userId);
    }

    @Override
    public CommandResponse add(JsonObject jsonObject) {
        return add(jsonObject, null);
    }

    @Override
    public CommandResponse add(JsonObject jsonObject, Task task) {
        taskService.updateTask(task, 5, "Start creating project " + jsonObject.getJSONAttrStr("name"));
        UserResponse currentUser = currentUserService.getCurrentUser();
        securityACLService.checkUser(currentUser);

        if (jsonObject.get("ontology") != null) {
            securityACLService.check(jsonObject.getJSONAttrLong("ontology"), Ontology.class, READ);
        }

        taskService.updateTask(task, 10, "Check retrieval consistency");
        CommandResponse commandResponse = executeCommand(new AddCommand(currentUser.id()), null,
            jsonObject);
        Project project = (Project) commandResponse.getObject();
        taskService.updateTask(task, 20, "Project " + project.getName() + " created");

        log.info("project=" + project + " json.users=" + jsonObject.get("users") + " json.admins=" + jsonObject.get(
            "admins"));
        int progress = 20;

        List<Long> users = jsonObject.getJSONAttrListLong("users", new ArrayList<>());
        List<Long> admins = jsonObject.getJSONAttrListLong("admins", new ArrayList<>());

        users.addAll(admins);
        users = users.stream().distinct().collect(Collectors.toList());

        for (Long userId : users) {
            Optional<User> optionalUser = userRepository.findById(userId);
            if (optionalUser.isPresent()) {
                log.info("addUserToProject project=" + project.getId() + " user=" + optionalUser.get().getId());
                projectMemberService.addUserToProject(optionalUser.get().getUsername(), project, false);
                progress = progress + (40 / users.size());
                taskService.updateTask(
                    task,
                    Math.min(100, progress),
                    "User " + optionalUser.get().getUsername() + " added as User"
                );
            }
        }

        for (Long userId : admins) {
            Optional<User> optionalUser = userRepository.findById(userId);
            if (optionalUser.isPresent() && !Objects.equals(
                optionalUser.get().getId(),
                currentUserService.getCurrentUser().id()
            )) {
                // current user is already in project
                log.info("addUserToProject (admin) project=" + project.getId() + " user=" + optionalUser.get().getId());
                projectMemberService.addUserToProject(optionalUser.get().getUsername(), project, true);
                progress = progress + (40 / admins.size());
                taskService.updateTask(
                    task,
                    Math.min(100, progress),
                    "User " + optionalUser.get().getUsername() + " added as Admin"
                );
            }
        }

        retrievalService.createStorage(project.getId().toString());

        return commandResponse;
    }

    public CommandResponse update(CytomineDomain domain, JsonObject jsonNewData, Transaction transaction) {
        return update(domain, jsonNewData, transaction, null);
    }

    public CommandResponse update(CytomineDomain domain, JsonObject jsonNewData, Transaction transaction, Task task) {
        Project project = (Project) domain;
        taskService.updateTask(task, 5, "Start editing project " + project.getName());
        UserResponse currentUser = currentUserService.getCurrentUser();
        securityACLService.check(project.container(), WRITE);
        Ontology ontology = project.getOntology();

        if (ontology != null && !Objects.equals(ontology.getId(), jsonNewData.getJSONAttrLong("ontology", 0L))) {
            boolean deleteTerms = jsonNewData.getJSONAttrBoolean("forceOntologyUpdate", false);
            long associatedTermsCount;
            long userAssociatedTermsCount = 0L;
            long reviewedAssociatedTermsCount = 0L;
            if (!deleteTerms) {
                userAssociatedTermsCount += annotationTermService.list(project).size();
            }
            reviewedAssociatedTermsCount += reviewedAnnotationService.countByProjectAndWithTerms(project);
            associatedTermsCount = userAssociatedTermsCount + reviewedAssociatedTermsCount;

            if (associatedTermsCount > 0) {
                String message = "This project has " + associatedTermsCount + " associated terms: ";
                if (!deleteTerms) {
                    message += userAssociatedTermsCount + " from project members, ";
                }
                message += reviewedAssociatedTermsCount + " reviewed. ";
                message += "The ontology cannot be updated.";
                throw new ForbiddenException(
                    message, Map.of(
                    "userAssociatedTermsCount", userAssociatedTermsCount,
                    "reviewedAssociatedTermsCount", reviewedAssociatedTermsCount
                )
                );
            }
            if (deleteTerms) {
                for (AnnotationTerm annotationTerm : annotationTermService.list(project)) {
                    annotationTermService.delete(annotationTerm, transaction, task, false);
                }
            }
        }

        String oldName = project.getName();

        CommandResponse commandResponse = executeCommand(
            new EditCommand(currentUser.id(), transaction),
            domain,
            jsonNewData
        );
        project = (Project) commandResponse.getObject();

        if (oldName != null && project.getName() != null && !oldName.equals(project.getName())) {
            try {
                meiliSearchService.renameProjectInImages(oldName, project.getName());
            } catch (Exception e) {
                log.warn("Could not rename project '{}' to '{}' in metadata", oldName, project.getName(), e);
            }
            String newName = project.getName();
            try {
                userService.listUsers(project).stream()
                    .filter(member -> iamProjectMembershipService.isExternal(member.username()))
                    .forEach(member -> iamProjectMembershipService.renameProject(
                        member.username(), oldName, newName));
            } catch (Exception e) {
                log.warn("Could not rename project '{}' to '{}' in IAM", oldName, newName, e);
            }
        }

        taskService.updateTask(task, 20, "Project " + project.getName() + " edited");

        List<Long> users = jsonNewData.getJSONAttrListLong("users", null);
        List<Long> admins = jsonNewData.getJSONAttrListLong("admins", null);
        List<Long> representatives = jsonNewData.getJSONAttrListLong("representatives", null);

        if (users != null) {
            List<Long> projectOldUsers = userService.listUsers(project)
                .stream()
                .map(UserResponse::id)
                .sorted()
                .collect(Collectors.toList()); //[a,b,c]
            List<Long> projectNewUsers = users.stream().sorted().collect(Collectors.toList()); //[a,b,x]
            List<Long> nextAdmins;
            if (admins != null) {
                nextAdmins = admins;
            } else {
                nextAdmins = userService.listAdmins(project)
                    .stream()
                    .map(UserResponse::id)
                    .sorted()
                    .collect(Collectors.toList()); //[a,b,c]
            }
            projectNewUsers.addAll(nextAdmins);  //add admin as user too
            projectNewUsers.add(currentUser.id());
            projectNewUsers = projectNewUsers.stream().distinct().collect(Collectors.toList());
            log.info("projectOldUsers=" + projectOldUsers);
            log.info("projectNewUsers=" + projectNewUsers);
            changeProjectUser(project, projectNewUsers, projectOldUsers, false, task, 20);
        }

        if (admins != null) {
            List<Long> projectOldAdmins = userService.listAdmins(project)
                .stream()
                .map(UserResponse::id)
                .sorted()
                .collect(Collectors.toList()); //[a,b,c]
            List<Long> projectNewAdmins = admins.stream().sorted().collect(Collectors.toList()); //[a,b,x]
            projectNewAdmins.add(currentUser.id());
            projectNewAdmins = projectNewAdmins.stream().distinct().collect(Collectors.toList());
            log.info("projectOldAdmins=" + projectOldAdmins);
            log.info("projectNewAdmins=" + projectNewAdmins);
            changeProjectUser(project, projectNewAdmins, projectOldAdmins, true, task, 60);
        }

        // here, an empty array is a valid argument
        if (representatives != null) {
            List<Long> projectOldReprs = projectRepresentativeUserService.listByProject(project)
                .stream()
                .map(x -> x.getUserId())
                .sorted()
                .collect(Collectors.toList()); //[a,b,c]
            List<Long> projectNewReprs = representatives.stream()
                .sorted()
                .distinct()
                .collect(Collectors.toList()); //[a,b,x]
            log.info("projectOldReprs=" + projectOldReprs);
            log.info("projectNewReprs=" + projectNewReprs);
            List<Long> projectAddReprs = new ArrayList<>(projectNewReprs);
            projectAddReprs.removeAll(projectOldReprs);
            List<Long> projectDeleteReprs = new ArrayList<>(projectOldReprs);
            projectDeleteReprs.removeAll(projectNewReprs);

            log.info("projectAddUser=" + projectAddReprs);
            log.info("projectDeleteUser=" + projectDeleteReprs);

            for (Long projectAddRepr : projectAddReprs) {
                Optional<User> optionalUser = userRepository.findById(projectAddRepr);
                if (optionalUser.isPresent()) {
                    log.info("projectAddReprs project=" + project + " user=" + optionalUser.get().getId());
                    ProjectRepresentativeUser pru = new ProjectRepresentativeUser();
                    pru.setProject(project);
                    pru.setUserId(optionalUser.get().getId());
                    projectRepresentativeUserService.add(pru.toJsonObject(urlApi));
                }
            }

            for (Long projectDeleteRepr : projectDeleteReprs) {
                Optional<User> optionalUser = userRepository.findById(projectDeleteRepr);
                if (optionalUser.isPresent()) {
                    log.info("projectDeleteReprs project=" + project + " user=" + optionalUser.get().getId());
                    Optional<ProjectRepresentativeUser> repr = projectRepresentativeUserService.find(
                        project,
                        optionalUser.get().getId()
                    );
                    repr.ifPresent(x -> projectRepresentativeUserService.delete(x, transaction, task, false));
                }
            }
        }
        return commandResponse;

    }

    private void changeProjectUser(
        Project project,
        List<Long> projectNewUsers,
        List<Long> projectOldUsers,
        boolean admin,
        Task task,
        int progressStart
    ) {
        int progress = progressStart;
        List<Long> projectAddUser = new ArrayList<>(projectNewUsers);
        projectAddUser.removeAll(projectOldUsers);

        List<Long> projectDeleteUser = new ArrayList<>(projectOldUsers);
        projectDeleteUser.removeAll(projectNewUsers);

        log.info("projectAddUser=" + projectAddUser);
        log.info("projectDeleteUser=" + projectDeleteUser);

        for (Long userId : projectAddUser) {
            Optional<User> optionalUser = userRepository.findById(userId);
            if (optionalUser.isPresent()) {
                log.info("addUserToProject project=" + project.getId() + " user=" + optionalUser.get().getId());
                projectMemberService.addUserToProject(optionalUser.get().getUsername(), project, admin);
                progress = progress + (40 / projectAddUser.size());
                taskService.updateTask(
                    task,
                    Math.min(100, progress),
                    "User " + optionalUser.get().getUsername() + " added as " + (admin ? "Admin" : "User")
                );
            }
        }

        for (Long userId : projectDeleteUser) {
            Optional<User> optionalUser = userRepository.findById(userId);
            if (optionalUser.isPresent()) {
                log.info("projectDeleteUser project=" + project.getId() + " user=" + optionalUser.get().getId());
                projectMemberService.deleteUserFromProject(optionalUser.get().getUsername(), optionalUser.get().getId(),
                    project, admin);
                log.info("changeProjectUser " + permissionService.hasACLPermission(
                    project,
                    optionalUser.get().getUsername(),
                    ADMINISTRATION
                ));
                progress = progress + (40 / projectAddUser.size());
                taskService.updateTask(
                    task,
                    Math.min(100, progress),
                    "User " + optionalUser.get().getUsername() + " removed as " + (admin ? "Admin" : "User")
                );
            }
        }
    }

    public List<Long> getActiveProjects() {
        Date xSecondAgo = DateUtils.addSeconds(new Date(), -120);
        List<Bson> requests = new ArrayList<>();
        requests.add(match(gte("created", xSecondAgo)));
        requests.add(group("$project"));
        MongoCollection<Document> persistentImageConsultation = mongoClient.getDatabase(mongoDatabaseName)
            .getCollection("persistentProjectConnection");
        List<Document> results = persistentImageConsultation.aggregate(requests)
            .into(new ArrayList<>());
        return results.stream().map(x -> x.getLong("_id")).collect(Collectors.toList());
    }

    public List<JsonObject> getActiveProjectsWithNumberOfUsers() {
        Date xSecondAgo = DateUtils.addSeconds(new Date(), -120);
        List<Bson> requests = new ArrayList<>();
        requests.add(match(gte("created", xSecondAgo)));
        requests.add(group(Document.parse("{project: '$project', user: '$user'}")));
        requests.add(group("$_id.project", Accumulators.sum("users", 1)));

        MongoCollection<Document> persistentImageConsultation = mongoClient.getDatabase(mongoDatabaseName)
            .getCollection("persistentProjectConnection");
        List<Document> results = persistentImageConsultation.aggregate(requests)
            .into(new ArrayList<>());

        List<JsonObject> tmp = results.stream()
            .map(x -> JsonObject.of("project", x.get("_id"), "users", x.get("users")))
            .collect(Collectors.toList());

        List<Project> projects = projectRepository.findAllByIdIn(tmp.stream()
            .map(x -> (Long) x.get("project"))
            .collect(Collectors.toList()));

        List<JsonObject> data = new ArrayList<>();
        for (Project project : projects) {
            JsonObject jsonObject = JsonObject.of("project", Project.getDataFromDomain(project));
            Optional<JsonObject> optEntry = tmp.stream()
                .filter(entry -> Objects.equals(project.getId(), entry.getJSONAttrLong("project")))
                .findFirst();
            jsonObject.put("users", optEntry.orElse(new JsonObject()).get("users"));
            data.add(jsonObject);
        }
        return data;
    }

    /**
     * Delete this domain
     *
     * @param domain       Domain to delete
     * @param transaction  Transaction link with this command
     * @param task         Task for this command
     * @param printMessage Flag if client will print or not confirm message
     * @return Response structure (code, old domain,..)
     */
    @Override
    public CommandResponse delete(CytomineDomain domain, Transaction transaction, Task task, boolean printMessage) {
        UserResponse currentUser = currentUserService.getCurrentUser();
        securityACLService.check(domain.container(), ADMINISTRATION);
        securityACLService.checkIsNotReadOnly(domain.container());
        Command c = new DeleteCommand(currentUser.id(), transaction);
        return executeCommand(c, domain, null);
    }

    protected void afterAdd(CytomineDomain domain, CommandResponse response) {
        log.info("Add permission on " + domain + " to " + currentUserService.getCurrentUsername());
        if (!permissionService.hasACLPermission(domain, READ)) {
            log.info("force to put it in list");
            permissionService.addPermission(domain, currentUserService.getCurrentUsername(), BasePermission.READ);
        }
        if (!permissionService.hasACLPermission(domain, ADMINISTRATION)) {
            log.info("force to put it in list");
            permissionService.addPermission(
                domain,
                currentUserService.getCurrentUsername(),
                BasePermission.ADMINISTRATION
            );
        }

        String creatorUsername = currentUserService.getCurrentUsername();
        if (iamProjectMembershipService.isExternal(creatorUsername)) {
            try {
                iamProjectMembershipService.addProject(creatorUsername, ((Project) domain).getName());
            } catch (Exception e) {
                log.warn("Could not add project {} to the IAM projects of user {}",
                    ((Project) domain).getName(), creatorUsername, e);
            }
        }

        if (projectRepresentativeUserService.find((Project) domain, currentUserService.getCurrentUser().id())
            .isEmpty()) {
            log.info("add creator "
                + currentUserService.getCurrentUsername()
                + " as representative for project "
                + domain);
            ProjectRepresentativeUser pru = new ProjectRepresentativeUser();
            pru.setProject((Project) domain);
            pru.setUserId(currentUserService.getCurrentUser().id());
            projectRepresentativeUserService.add(pru.toJsonObject(urlApi));
        }

    }

    protected void beforeUpdate(CytomineDomain domain) {
        Project project = (Project) domain;
        project.setCountAnnotations(annotationDomainRepository.countAllUserAnnotationAndProject(domain.getId()));
        project.setCountReviewedAnnotations(
            annotationDomainRepository.countAllReviewedAnnotationAndProject(domain.getId())
        );
        project.setCountImages(imageInstanceRepository.countAllByProject(project));
    }

    protected void beforeDelete(CytomineDomain domain) {
        Project project = (Project) domain;
        commandHistoryRepository.deleteAllByProject(project);
        undoStackItemRepository.deleteAllByCommandProject(project);
        redoStackItemRepository.deleteAllByCommandProject(project);
        commandRepository.deleteAllByProject(project);
        retrievalService.deleteStorage(project.getId().toString());
        try {
            userService.listUsers(project).stream()
                .filter(member -> iamProjectMembershipService.isExternal(member.username()))
                .forEach(member -> iamProjectMembershipService.removeProject(member.username(), project.getName()));
        } catch (Exception e) {
            log.warn("Could not remove project {} from the IAM projects of its external members", project.getName(),
                e);
        }
    }

    public List<Object> getStringParamsI18n(CytomineDomain domain) {
        return List.of(domain.getId(), ((Project) domain).getName());
    }

    public void checkDoNotAlreadyExist(CytomineDomain domain) {
        Project project = (Project) domain;
        if (project != null && project.getName() != null) {
            if (projectRepository.findByName(project.getName())
                .stream()
                .anyMatch(x -> !Objects.equals(x.getId(), project.getId()))) {
                throw new AlreadyExistException("Project " + project.getName() + " already exist!");
            }
        }
    }

    public void deleteDependencies(CytomineDomain domain, Transaction transaction, Task task) {
        deleteDependentImageInstance((Project) domain, transaction, task);
        deleteDependentRepresentativeUser((Project) domain);
        deleteDependentMetadata(domain, transaction, task);
    }

    private void deleteDependentRepresentativeUser(Project domain) {
        projectRepresentativeUserRepository.deleteAll(projectRepresentativeUserService.listByProject(domain));
    }

    private void deleteDependentImageInstance(Project project, Transaction transaction, Task task) {
        taskService.updateTask(
            task,
            (task != null ? "Delete " + imageInstanceRepository.countAllByProject(project) + " images" : "")
        );
        imageInstanceService.deleteAllForProject(project, transaction, task);
    }

    @Override
    public Class currentDomain() {
        return Project.class;
    }

    @Override
    public CytomineDomain createFromJSON(JsonObject json) {
        return new Project().buildDomainFromJson(json, getEntityManager());
    }

    public String getUserIdsFromProject(Long projectId) {
        return userRepository.findAllUsersByProjectId(projectId)
            .stream()
            .map(user -> user.getId().toString())
            .collect(Collectors.joining(","));
    }
}
