package be.cytomine.service.security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import jakarta.persistence.TupleElement;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.time.DateUtils;
import org.cytomine.common.exceptions.AlreadyExistException;
import org.cytomine.common.exceptions.ConstraintException;
import org.cytomine.common.exceptions.CytomineMethodNotYetImplementedException;
import org.cytomine.common.exceptions.ObjectNotFoundException;
import org.cytomine.common.exceptions.WrongArgumentException;
import org.cytomine.common.repository.http.OntologyHttpContract;
import org.cytomine.common.repository.http.UserHttpContract;
import org.cytomine.common.repository.http.UserRoleHttpContract;
import org.cytomine.common.repository.model.command.payload.response.UserResponse;
import org.cytomine.common.repository.model.ontology.payload.OntologyLight;
import org.cytomine.common.repository.utils.SpringPageCrawler;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ReflectionUtils;

import be.cytomine.domain.CytomineDomain;
import be.cytomine.domain.command.AddCommand;
import be.cytomine.domain.command.Command;
import be.cytomine.domain.command.DeleteCommand;
import be.cytomine.domain.command.EditCommand;
import be.cytomine.domain.command.Transaction;
import be.cytomine.domain.image.ImageInstance;
import be.cytomine.domain.image.server.Storage;
import be.cytomine.domain.ontology.AnnotationTerm;
import be.cytomine.domain.ontology.ReviewedAnnotation;
import be.cytomine.domain.ontology.UserAnnotation;
import be.cytomine.domain.project.Project;
import be.cytomine.domain.project.ProjectDefaultLayer;
import be.cytomine.domain.project.ProjectRepresentativeUser;
import be.cytomine.domain.security.SecRole;
import be.cytomine.domain.security.SecUserSecRole;
import be.cytomine.domain.security.User;
import be.cytomine.domain.social.LastConnection;
import be.cytomine.domain.social.PersistentProjectConnection;
import be.cytomine.dto.Account;
import be.cytomine.dto.auth.AuthInformation;
import be.cytomine.mapper.UserMapper;
import be.cytomine.repository.command.CommandHistoryRepository;
import be.cytomine.repository.command.CommandRepository;
import be.cytomine.repository.command.RedoStackItemRepository;
import be.cytomine.repository.command.UndoStackItemRepository;
import be.cytomine.repository.image.ImageInstanceRepository;
import be.cytomine.repository.image.NestedImageInstanceRepository;
import be.cytomine.repository.image.UploadedFileRepository;
import be.cytomine.repository.image.server.StorageRepository;
import be.cytomine.repository.ontology.AnnotationIndexRepository;
import be.cytomine.repository.ontology.AnnotationTermRepository;
import be.cytomine.repository.ontology.ReviewedAnnotationRepository;
import be.cytomine.repository.ontology.UserAnnotationRepository;
import be.cytomine.repository.project.ProjectDefaultLayerRepository;
import be.cytomine.repository.project.ProjectRepository;
import be.cytomine.repository.project.ProjectRepresentativeUserRepository;
import be.cytomine.repository.security.AclRepository;
import be.cytomine.repository.security.SecRoleRepository;
import be.cytomine.repository.security.SecUserSecRoleRepository;
import be.cytomine.repository.security.UserRepository;
import be.cytomine.repositorynosql.social.AnnotationActionRepository;
import be.cytomine.repositorynosql.social.LastConnectionRepository;
import be.cytomine.repositorynosql.social.PersistentImageConsultationRepository;
import be.cytomine.repositorynosql.social.PersistentProjectConnectionRepository;
import be.cytomine.service.CurrentRoleService;
import be.cytomine.service.CurrentUserService;
import be.cytomine.service.ModelService;
import be.cytomine.service.PermissionService;
import be.cytomine.service.UrlApi;
import be.cytomine.service.image.ImageInstanceService;
import be.cytomine.service.image.server.StorageService;
import be.cytomine.service.ontology.AnnotationTermService;
import be.cytomine.service.ontology.ReviewedAnnotationService;
import be.cytomine.service.ontology.UserAnnotationService;
import be.cytomine.service.project.ProjectDefaultLayerService;
import be.cytomine.service.project.ProjectRepresentativeUserService;
import be.cytomine.service.search.UserSearchExtension;
import be.cytomine.service.social.ImageConsultationService;
import be.cytomine.service.social.ProjectConnectionService;
import be.cytomine.service.social.UserPositionService;
import be.cytomine.utils.CommandResponse;
import be.cytomine.utils.JsonObject;
import be.cytomine.utils.PageUtils;
import be.cytomine.utils.SQLUtils;
import be.cytomine.utils.Task;
import be.cytomine.utils.filters.SearchParameterEntry;

import static org.cytomine.common.repository.model.Role.ROLE_ADMIN;
import static org.cytomine.common.repository.model.Role.ROLE_GUEST;
import static org.cytomine.common.repository.model.Role.ROLE_USER;
import static org.springframework.security.acls.domain.BasePermission.ADMINISTRATION;
import static org.springframework.security.acls.domain.BasePermission.READ;

@Slf4j
@RequiredArgsConstructor
@Service
@Transactional
public class UserService extends ModelService {

    private final AccountService accountService;

    private final AclRepository aclRepository;

    private final AnnotationActionRepository annotationActionRepository;

    private final AnnotationIndexRepository annotationIndexRepository;

    private final AnnotationTermRepository annotationTermRepository;

    private final AnnotationTermService annotationTermService;

    private final CommandHistoryRepository commandHistoryRepository;

    private final CommandRepository commandRepository;

    private final CurrentRoleService currentRoleService;

    private final CurrentUserService currentUserService;

    private final ImageConsultationService imageConsultationService;

    private final ImageInstanceRepository imageInstanceRepository;

    private final ImageInstanceService imageInstanceService;

    private final LastConnectionRepository lastConnectionRepository;

    private final NestedImageInstanceRepository nestedImageInstanceRepository;

    private final OntologyHttpContract ontologyHttpContract;

    private final PermissionService permissionService;

    private final PersistentImageConsultationRepository persistentImageConsultationRepository;

    private final PersistentProjectConnectionRepository persistentProjectConnectionRepository;

    private final ProjectConnectionService projectConnectionService;

    private final ProjectDefaultLayerRepository projectDefaultLayerRepository;

    private final ProjectDefaultLayerService projectDefaultLayerService;

    private final ProjectRepository projectRepository;

    private final ProjectRepresentativeUserRepository projectRepresentativeUserRepository;

    private final ProjectRepresentativeUserService projectRepresentativeUserService;

    private final RedoStackItemRepository redoStackItemRepository;

    private final ReviewedAnnotationRepository reviewedAnnotationRepository;

    private final ReviewedAnnotationService reviewedAnnotationService;

    private final SecRoleRepository secRoleRepository;

    private final SecUserSecRoleRepository secSecUserSecRoleRepository;

    private final SecurityACLService securityACLService;

    private final UserRoleHttpContract userRoleHttpContract;

    private final StorageRepository storageRepository;

    private final StorageService storageService;

    private final UndoStackItemRepository undoStackItemRepository;

    private final UploadedFileRepository uploadedFileRepository;

    private final UserAnnotationRepository userAnnotationRepository;

    private final UserAnnotationService userAnnotationService;

    private final UserPositionService userPositionService;

    private final UserRepository userRepository;

    private final UserHttpContract userHttpContract;

    private final UserMapper userMapper;

    private final SpringPageCrawler springPageCrawler;

    private final UrlApi urlApi;

    public Optional<UserResponse> findByPublicKey(String publicKey) {
        securityACLService.checkGuest(currentUserService.getCurrentUser());
        return userRepository.findByPublicKey(publicKey).map(userMapper::map);
    }

    /** User whose {@code reference} stores the identity provider subject ({@code sub}) claim. */
    public Optional<User> findUserByReference(String reference) {
        return userRepository.findByReference(reference);
    }

    /** User with the exact username, empty when no such user exists. */
    public Optional<User> findUserByUsername(String username) {
        return userRepository.findByUsername(username);
    }

    /** Plain persistence of already-staged user attributes, without command history. */
    public User save(User user) {
        return userRepository.save(user);
    }

    /**
     * Replaces every role currently granted to the user by the single cumulative role matching the source
     * authentication authorities (ADMIN beats USER beats GUEST). Used for token-authenticated users whose
     * managed roles are owned by the identity provider, not by Cytomine.
     */
    public void syncCumulativeRole(User user, Set<String> rolesFromAuthentication) {
        secSecUserSecRoleRepository.deleteAllByIdInBatch(
            secSecUserSecRoleRepository.findAllBySecUser(user).stream().map(SecUserSecRole::getId).toList());
        secSecUserSecRoleRepository.flush();
        SecUserSecRole cumulativeRole = new SecUserSecRole();
        if (rolesFromAuthentication.contains(ROLE_ADMIN.toString())) {
            cumulativeRole.setSecRole(secRoleRepository.getByAuthority(ROLE_ADMIN.toString()));
        } else if (rolesFromAuthentication.contains(ROLE_USER.toString())) {
            cumulativeRole.setSecRole(secRoleRepository.getByAuthority(ROLE_USER.toString()));
        } else {
            cumulativeRole.setSecRole(secRoleRepository.getByAuthority(ROLE_GUEST.toString()));
        }
        cumulativeRole.setSecUser(user);
        secSecUserSecRoleRepository.save(cumulativeRole);
    }

    public AuthInformation getAuthenticationRoles(UserResponse user) {
        AuthInformation authInformation = new AuthInformation();
        authInformation.setAdmin(currentRoleService.isAdmin(user));
        authInformation.setUser(!authInformation.getAdmin() && currentRoleService.isUser(user));
        authInformation.setGuest(
            !authInformation.getAdmin() && !authInformation.getUser() && currentRoleService.isGuest(user));

        authInformation.setAdminByNow(currentRoleService.isAdminByNow(user));
        authInformation.setUserByNow(!authInformation.getAdminByNow() && currentRoleService.isUserByNow(user));
        authInformation.setGuestByNow(
            !authInformation.getAdminByNow() && !authInformation.getUserByNow() && currentRoleService.isGuestByNow(
                user));

        return authInformation;
    }

    // TODO 2024.2
    public Page<Map<String, Object>> list(List<SearchParameterEntry> searchParameters, String sortColumn,
        String sortDirection, Long max, Long offset) {

        securityACLService.checkGuest(currentUserService.getCurrentUser());

        if (sortColumn == null) {
            sortColumn = "username";
        }
        if (sortDirection == null) {
            sortDirection = "asc";
        }

        if (ReflectionUtils.findField(User.class, sortColumn) == null && !(List.of("fullName").contains(sortColumn))) {
            throw new CytomineMethodNotYetImplementedException(
                "User list sorted by " + sortColumn + "is not implemented");
        }

        Optional<SearchParameterEntry> multiSearch =
            searchParameters.stream().filter(x -> x.getProperty().equals("fullName")).findFirst();

        String select = "SELECT u.*, r.authority as role ";
        String from = "FROM sec_user u " + "LEFT JOIN sec_user_sec_role susr ON u.id = susr.sec_user_id "
            + "LEFT JOIN sec_role r ON susr.sec_role_id = r.id ";
        String where = "WHERE true ";
        String search = "";
        String groupBy = "";
        String sort;

        Map<String, Object> mapParams = new HashMap<>();

        where += " AND u.deleted IS NULL ";

        if (multiSearch.isPresent()) {
            String value = ((String) multiSearch.get().getValue()).toLowerCase();
            value = "%" + value + "%";
            where += " and (u.name ILIKE :name OR u.username ILIKE :name) ";
            mapParams.put("name", value);
        }

        if (sortColumn.equals("fullName")) {
            sort = "ORDER BY u.name " + sortDirection + ", u.id ";
        } else if (!sortColumn.equals("id")) { //avoid random sort when multiple values of the
            sort = "ORDER BY u." + sortColumn + " " + sortDirection + ", u.id ";
        } else {
            sort = "ORDER BY u." + sortColumn + " " + sortDirection + " ";
        }

        String request = select + from + where + search + groupBy + sort;

        if (max > 0) {
            request += " LIMIT " + max;
        }
        if (offset > 0) {
            request += " OFFSET " + offset;
        }

        Query query = getEntityManager().createNativeQuery(request, Tuple.class);
        for (Map.Entry<String, Object> entry : mapParams.entrySet()) {
            query.setParameter(entry.getKey(), entry.getValue());
        }
        List<Tuple> resultList = compactUserTuples(query.getResultList());
        List<Map<String, Object>> results = new ArrayList<>();
        for (Tuple rowResult : resultList) {
            JsonObject result = new JsonObject();
            for (TupleElement<?> element : rowResult.getElements()) {
                Object value = rowResult.get(element.getAlias());
                String alias = SQLUtils.toCamelCase(element.getAlias());
                result.put(alias, value);
            }
            result.put("language", result.getJSONAttrStr("language", "ENGLISH"));
            JsonObject object = User.getDataFromDomain(new User().buildDomainFromJson(result, getEntityManager()));
            object.put("role", rowResult.get("role"));
            results.add(object);
        }
        request = "SELECT COUNT(DISTINCT U.id) " + from + where + search;
        query = getEntityManager().createNativeQuery(request);
        for (Map.Entry<String, Object> entry : mapParams.entrySet()) {
            query.setParameter(entry.getKey(), entry.getValue());
        }
        long count = (Long) query.getResultList().get(0);

        return PageUtils.buildPageFromPageResults(results, max, offset, count);
    }

    private List<Tuple> compactUserTuples(List<Tuple> resultList) {
        Map<Long, Tuple> compactedMap = new LinkedHashMap<>();

        // Define hierarchy weights
        Map<String, Integer> hierarchy = Map.of("ROLE_ADMIN", 3, "ROLE_USER", 2, "ROLE_GUEST", 1);

        for (Tuple currentTuple : resultList) {
            // Extract the user
            Long userId = ((Number) currentTuple.get("id")).longValue();
            String currentRole = (String) currentTuple.get("role");

            if (!compactedMap.containsKey(userId)) {
                compactedMap.put(userId, currentTuple);
            } else {
                Tuple existingTuple = compactedMap.get(userId);
                String existingRole = (String) existingTuple.get("role");

                int existingWeight = hierarchy.getOrDefault(existingRole, 0);
                int currentWeight = hierarchy.getOrDefault(currentRole, 0);

                if (currentWeight > existingWeight) {
                    compactedMap.put(userId, currentTuple);
                }
            }
        }

        return new ArrayList<>(compactedMap.values());
    }

    public Page<JsonObject> listUsersExtendedByProject(Project project, UserSearchExtension userSearchExtension,
        List<SearchParameterEntry> searchParameters, String sortColumn, String sortDirection, Long max, Long offset) {

        if (ReflectionUtils.findField(User.class, sortColumn) == null && !(List.of("projectRole", "fullName",
            "lastImageName", "lastConnection", "frequency").contains(sortColumn))) {
            throw new CytomineMethodNotYetImplementedException(
                "User list sorted by " + sortColumn + "is not implemented");
        }
        if (sortColumn.equals("lastImageName") && !userSearchExtension.isWithLastImage()) {
            throw new WrongArgumentException("Cannot sort on lastImageName without argument withLastImage");
        }
        if (sortColumn.equals("lastConnection") && !userSearchExtension.isWithLastConnection()) {
            throw new WrongArgumentException("Cannot sort on lastConnection without argument withLastConnection");
        }
        if (sortColumn.equals("frequency") && !userSearchExtension.isWithNumberConnections()) {
            throw new WrongArgumentException("Cannot sort on frequency without argument withNumberConnections");
        }

        if (userSearchExtension == null || userSearchExtension.noExtension()) {
            return listUsersByProject(project, searchParameters, sortColumn, sortDirection, max, offset);
        } else {
            List<JsonObject> results = new ArrayList<>();
            Page<JsonObject> users;
            List<JsonObject> images;
            List<JsonObject> connections;
            List<JsonObject> frequencies;

            boolean usersFetched = false;
            boolean consultationsFetched = false;
            boolean connectionsFetched = false;
            boolean frequenciessFetched = false;

            List<Long> userIds;

            if (ReflectionUtils.findField(User.class, sortColumn) != null || sortColumn.equals("projectRole")) {
                users = this.listUsersByProject(project, searchParameters, sortColumn, sortDirection, max, offset);
                usersFetched = true;
            } else {
                users = this.listUsersByProject(project, searchParameters, "id", "asc", 0L, 0L);
            }
            userIds = users.stream().map(x -> (Long) x.get("id")).collect(Collectors.toList());
            Map<Long, JsonObject> userMap =
                users.stream().collect(Collectors.toMap(JsonObject::getId, Function.identity()));

            switch (sortColumn) {
                case "lastImageName":
                    images =
                        imageConsultationService.lastImageOfGivenUsersByProject(project, userIds, "name", sortDirection,
                            max, offset);
                    results = images.stream().map(x -> JsonObject.of("id", x.get("user"), "lastImage", x.get("image")))
                        .collect(Collectors.toList());
                    userIds = results.stream().map(x -> (Long) x.get("id")).collect(Collectors.toList());
                    consultationsFetched = true;
                    break;
                case "lastConnection":
                    connections =
                        projectConnectionService.lastConnectionOfGivenUsersInProject(project, userIds, "created",
                            sortDirection, max, offset);
                    results = connections.stream().map(x -> JsonObject.of("id", x.get("user"), "lastConnection",
                            (x.get("created") != null ? ((Date) x.get("created")).getTime() : null)))
                        .collect(Collectors.toList());
                    userIds = results.stream().map(x -> (Long) x.get("id")).collect(Collectors.toList());
                    connectionsFetched = true;
                    break;
                case "frequency":
                    frequencies =
                        projectConnectionService.numberOfConnectionsOfGivenByProject(project, userIds, "frequency",
                            sortDirection, max, offset);
                    results = frequencies.stream().map(x -> JsonObject.of("id", x.get("user"), "numberConnections",
                        x.getJSONAttrInteger("frequency", 0))).collect(Collectors.toList());
                    userIds = results.stream().map(x -> (Long) x.get("id")).collect(Collectors.toList());
                    frequenciessFetched = true;
                    break;
                default:
                    break;
            }

            if (!usersFetched) {
                for (JsonObject entry : results) {
                    Map<String, Object> userJson = userMap.get((Long) entry.get("id"));
                    entry.putAll(userJson);
                }
            }
            if (!consultationsFetched && userSearchExtension.isWithLastImage()) {
                images = imageConsultationService.lastImageOfUsersByProject(project, userIds, "id", "asc", 0L, 0L);
                Map<Long, JsonObject> imagesMap =
                    images.stream().collect(Collectors.toMap(x -> x.getJSONAttrLong("user"), Function.identity()));
                for (JsonObject entry : results) {
                    Optional<Map<String, Object>> image = Optional.ofNullable(imagesMap.get(entry.getId()));
                    entry.put("lastImage", image.map(x -> x.get("image")).orElse(null));
                }
                consultationsFetched = true;
            }
            if (!connectionsFetched && userSearchExtension.isWithLastConnection()) {
                connections = projectConnectionService.lastConnectionInProject(project, userIds, "id", "asc", 0L, 0L);
                Map<Long, JsonObject> connectionsMap =
                    connections.stream().collect(Collectors.toMap(x -> x.getJSONAttrLong("user"), Function.identity()));
                for (JsonObject user : results) {
                    Optional<Map<String, Object>> connection = Optional.ofNullable(connectionsMap.get(user.getId()));
                    user.put("lastConnection",
                        connection.map(x -> (x.get("created") != null ? ((Date) x.get("created")).getTime() : null))
                            .orElse(null));
                }
                connectionsFetched = true;
            }
            if (!frequenciessFetched && userSearchExtension.isWithNumberConnections()) {
                frequencies =
                    projectConnectionService.numberOfConnectionsByProjectAndUser(project, userIds, "id", "asc", 0L, 0L);
                Map<Long, JsonObject> frequencyMap =
                    frequencies.stream().collect(Collectors.toMap(x -> x.getJSONAttrLong("user"), Function.identity()));
                for (JsonObject user : results) {
                    Optional<JsonObject> frequency = Optional.ofNullable(frequencyMap.get(user.getId()));
                    user.put("numberConnections",
                        frequency.map(x -> x.getJSONAttrInteger("frequency", 0)).orElse(null));
                }
                frequenciessFetched = true;
            }
            return PageUtils.buildPageFromPageResults(results, max, offset, (long) results.size());
        }

    }

    public Page<JsonObject> listUsersByProject(Project project, List<SearchParameterEntry> searchParameters,
        String sortColumn, String sortDirection, Long max, Long offset) {
        securityACLService.check(project, READ);
        // migration from grails: parameter boolean withProjectRole is always true
        Optional<SearchParameterEntry> onlineUserSearch =
            searchParameters.stream().filter(x -> x.getProperty().equals("status") && x.getValue().equals("online"))
                .findFirst();
        Optional<SearchParameterEntry> multiSearch =
            searchParameters.stream().filter(x -> x.getProperty().equals("fullName")).findFirst();
        Optional<SearchParameterEntry> projectRoleSearch =
            searchParameters.stream().filter(x -> x.getProperty().equals("projectRole")).findFirst();

        String select = "select distinct user ";
        String from =
            "from ProjectRepresentativeUser r right outer join User user ON (r.userId = user.id and r.project.id = "
                + project.getId() + "), " + "AclObjectIdentity as aclObjectId, AclEntry as aclEntry, AclSid as aclSid ";
        String where =
            "where aclObjectId.objectId = " + project.getId() + " " + "and aclEntry.aclObjectIdentity = aclObjectId "
                + "and aclEntry.sid = aclSid " + "and aclSid.sid = user.username ";
        String groupBy = "";
        String order = "";
        String having = "";

        if (multiSearch.isPresent()) {
            String value = ((String) multiSearch.get().getValue()).toLowerCase();
            where += " and (lower(user.username) like '%$value%' or lower(user.name) like '%" + value + "%') ";
        }
        if (onlineUserSearch.isPresent()) {
            List<Long> onlineUsers = getAllOnlineUserIds(project);
            if (onlineUsers.isEmpty()) {
                return Page.empty();
            }
            where +=
                " and user.id in (" + onlineUsers.stream().map(String::valueOf).collect(Collectors.joining(",")) + ") ";
        }

        if (projectRoleSearch.isPresent()) {
            List<String> roles = (projectRoleSearch.get().getValue() instanceof String)
                ? List.of((String) projectRoleSearch.get().getValue())
                : (List<String>) projectRoleSearch.get().getValue();
            having += " HAVING MAX(CASE WHEN r.id IS NOT NULL THEN 'representative' "
                + "WHEN aclEntry.mask = 16 THEN 'manager' " + "ELSE 'contributor' END) IN (" + roles.stream()
                .map(x -> "'" + x + "'").collect(Collectors.joining(",")) + ")";
        }

        //works because 'contributor' < 'manager' < 'representative'
        select += ", MAX( CASE WHEN r.id IS NOT NULL THEN 'representative'\n"
            + "     WHEN aclEntry.mask = 16 THEN 'manager'\n" + "     ELSE 'contributor'\n" + " END) as role ";
        groupBy = "GROUP BY user.id, user.accountExpired, user.accountLocked, user.created, user.enabled, user.origin, "
            + "user.password, user.passwordExpired, user.privateKey, user.publicKey, user.updated, user.username, "
            + "user.version, user.email, user.firstname, user.isDeveloper, user.language, user.lastname, user.creator, "
            + "user.name, user.reference";

        if (sortColumn.equals("projectRole")) {
            sortColumn = "role";
        } else if (sortColumn.equals("fullName")) {
            sortColumn = "user.name";
        } else {
            sortColumn = "user." + sortColumn;
        }
        order = " order by " + sortColumn + " " + sortDirection;

        String request = select + from + where + groupBy + having + order;

        Query query = getEntityManager().createQuery(request, Object[].class);

        if (max > 0) {
            query.setMaxResults(max.intValue());
        }
        if (offset > 0) {
            query.setFirstResult(offset.intValue());
        }

        List<JsonObject> results = new ArrayList<>();
        List<Object[]> resultList = query.getResultList();
        for (Object[] row : resultList) {
            JsonObject jsonObject = ((User) row[0]).toJsonObject(urlApi);
            jsonObject.put("role", (String) row[1]);
            results.add(jsonObject);
        }

        request = "SELECT COUNT(DISTINCT user) " + from + where;
        query = getEntityManager().createQuery(request);
        long count = ((Long) query.getResultList().get(0));
        Page<JsonObject> page = PageUtils.buildPageFromPageResults(results, max, offset, count);
        return page;

    }

    public List<UserResponse> listAdmins(Project project) {
        return listAdmins(project, true);
    }

    public List<UserResponse> listAdmins(Project project, boolean checkPermission) {
        if (checkPermission) {
            securityACLService.check(project, READ);
        }
        return userRepository.findAllAdminsByProjectId(project.getId()).stream().map(userMapper::map).toList();
    }

    public Optional<User> findCreator(Project project) {
        securityACLService.check(project, READ);
        return aclRepository.listCreators(project.getId(), aclRepository.getAclClassId(Project.class.getName()))
            .stream().findFirst();
    }

    public List<UserResponse> listUsers(Project project) {
        securityACLService.check(project, READ);
        return userRepository.findAllUsersByProjectId(project.getId()).stream().map(userMapper::map).toList();
    }

    public List<UserResponse> listUsers(long ontologyId) {
        //TODO:: Not optim code a single SQL request will be very faster
        List<UserResponse> users = new ArrayList<>();
        List<Project> projects = projectRepository.findAllByOntologyId(ontologyId);
        for (Project project : projects) {
            users.addAll(listUsers(project));
        }
        return users.stream().distinct().collect(Collectors.toList());
    }

    public List<User> listUsers(Storage storage) {
        securityACLService.check(storage, READ);
        return userRepository.findAllUsersByStorageId(storage.getId());
    }

    /**
     * List all layers from a project Each user has its own layer If project has private layer, just get current user
     * layer
     */
    public List<UserResponse> listLayers(Project project) {
        UserResponse currentUser = currentUserService.getCurrentUser();
        securityACLService.check(project, READ, currentUser);

        List<UserResponse> humanAdmins = listAdmins(project);
        List<UserResponse> humanUsers = listUsers(project);

        List<UserResponse> humanUsersFormatted = humanUsers.stream().toList();

        List<UserResponse> layersFormatted = new ArrayList<>();

        if (permissionService.hasACLPermission(project, ADMINISTRATION, currentRoleService.isAdminByNow(currentUser))
            || (!project.isHideAdminsLayers() && !project.isHideUsersLayers())) {
            layersFormatted.addAll(humanUsersFormatted);
        } else if (project.isHideAdminsLayers() && !project.isHideUsersLayers()) {
            Set<Long> humanAdminsIds = humanAdmins.stream().map(UserResponse::id).collect(Collectors.toSet());
            layersFormatted.addAll(
                humanUsersFormatted.stream().filter(x -> !humanAdminsIds.contains(x.id())).toList());
        } else if (!project.isHideAdminsLayers()) {
            layersFormatted.addAll(humanAdmins.stream().toList());
        }

        boolean isProjectMember = humanUsers.stream().anyMatch(u -> u.id() == currentUser.id());
        boolean hasOwnLayer = layersFormatted.stream().anyMatch(x -> x.id() == currentUser.id());
        if (isProjectMember && !hasOwnLayer) {
            layersFormatted.add(currentUser);
        }

        return layersFormatted;
    }

    public List<JsonObject> getAllOnlineUserWithTheirPositions(Project project) {
        //Get all project user online
        List<Long> usersId = this.getAllFriendsUsersOnline(project).stream()
            .map(UserResponse::id).collect(Collectors.toList());
        List<JsonObject> usersWithPosition = userPositionService.findUsersPositions(project);
        usersId.removeAll(usersWithPosition.stream().map(JsonObject::getId).toList());

        for (Long userId : usersId) {
            usersWithPosition.add(JsonObject.of("id", userId, "position", new ArrayList<>()));
        }

        return usersWithPosition;
    }

    public JsonObject getResumeActivities(Project project, UserResponse user) {
        securityACLService.checkIsSameUserOrAdminContainer(project, user.id(), currentUserService.getCurrentUser());
        JsonObject jsonObject = new JsonObject();

        jsonObject.put("firstConnection",
            persistentProjectConnectionRepository.findAllByUserAndProject(user.id(), project.getId(),
                    PageRequest.of(0, 1, Sort.by(Sort.Direction.ASC, "created"))).stream().findFirst()
                .map(PersistentProjectConnection::getCreated).orElse(null));
        jsonObject.put("lastConnection",
            persistentProjectConnectionRepository.findAllByUserAndProject(user.id(), project.getId(),
                    PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "created"))).stream().findFirst()
                .map(PersistentProjectConnection::getCreated).orElse(null));

        jsonObject.put("totalAnnotations", userAnnotationService.count(user.id(), project));
        jsonObject.put("totalConnections",
            persistentProjectConnectionRepository.countAllByProjectAndUser(project.getId(), user.id()));
        jsonObject.put("totalConsultations",
            persistentImageConsultationRepository.countByProjectAndUser(project.getId(), user.id()));
        jsonObject.put("totalAnnotationSelections",
            annotationActionRepository.countByProjectAndUserAndAction(project.getId(), user.id(), "select"));

        return jsonObject;
    }

    public List<JsonObject> getUsersWithLastActivities(Project project) {
        List<JsonObject> results = new ArrayList<>();
        List<UserResponse> users = listUsers(project).stream().sorted(Comparator.comparing(UserResponse::id)).toList();

        Map<Long, JsonObject> connections =
            projectConnectionService.lastConnectionInProject(project, null, "user", "asc", 0L, 0L).stream()
                .collect(Collectors.toMap(x -> x.getJSONAttrLong("user"), Function.identity()));
        Map<Long, JsonObject> frequencies =
            projectConnectionService.numberOfConnectionsByProjectAndUser(project, null, "user", "asc", 0L, 0L).stream()
                .collect(Collectors.toMap(x -> x.getJSONAttrLong("user"), Function.identity()));
        Map<Long, JsonObject> images =
            imageConsultationService.lastImageOfUsersByProject(project, null, "user", "asc", 0L, 0L).stream()
                .collect(Collectors.toMap(x -> x.getJSONAttrLong("user"), Function.identity()));

        for (UserResponse user : users) {
            if (user != null) {
                JsonObject image = images.get(user.id());
                JsonObject connection = connections.get(user.id());
                JsonObject frequency = frequencies.get(user.id());

                JsonObject jsonObject = new JsonObject();
                jsonObject.put("id", user.id());
                jsonObject.put("username", user.username());
                jsonObject.put("name", user.name());
                jsonObject.put("fullName", user.fullName());
                jsonObject.put("lastImageId", (image != null ? image.get("image") : null));
                jsonObject.put("lastImageName", (image != null ? image.get("imageName") : null));
                jsonObject.put("lastConnection", (connection != null ? connection.get("created") : null));
                jsonObject.put("frequency", (frequency != null ? frequency.get("frequency") : 0));
                results.add(jsonObject);
            }

        }
        return results;
    }

    /**
     * Get all online user
     */
    public List<UserResponse> getAllOnlineUsers() {
        securityACLService.checkGuest(currentUserService.getCurrentUser());
        //get date with -X secondes
        Date xSecondAgo = DateUtils.addSeconds(new Date(), -300);
        // TODO: could be improve regarding performance...
        List<LastConnection> connections = lastConnectionRepository.findAllByCreatedAfter(xSecondAgo);
        List<Long> userIds = connections.stream().map(LastConnection::getUser).distinct().collect(Collectors.toList());
        return userRepository.findAllByIdIn(userIds).stream().map(userMapper::map).toList();
    }

    /**
     * Get all online user for a project
     */
    public List<User> getAllOnlineUsers(Project project) {
        securityACLService.check(project, READ);
        return userRepository.findAllByIdIn(getAllOnlineUserIds(project));
    }

    /**
     * Get all online userIds for a project
     */
    public List<Long> getAllOnlineUserIds(Project project) {
        securityACLService.checkGuest(currentUserService.getCurrentUser());
        //get date with -X secondes
        Date xSecondAgo = DateUtils.addSeconds(new Date(), -300);
        // TODO: could be improve regarding performance...
        List<LastConnection> connections =
            lastConnectionRepository.findAllByProjectAndCreatedAfter(project.getId(), xSecondAgo);
        List<Long> userIds = connections.stream().map(LastConnection::getUser).distinct().collect(Collectors.toList());
        return userIds;
    }

    /**
     * Get all user that share at least a same project as user from argument
     */
    public List<UserResponse> getAllFriendsUsers(UserResponse user) {
        securityACLService.checkIsSameUser(user.id(), currentUserService.getCurrentUser());
        return userRepository.findAllUsersSharingAccessToSameProject(user.username()).stream().map(userMapper::map)
            .toList();
    }

    /**
     * Get all online user that share at least a same project as user from argument
     */
    public List<UserResponse> getAllFriendsUsersOnline(UserResponse user) {
        securityACLService.checkIsSameUser(user.id(), currentUserService.getCurrentUser());
        List<UserResponse> friends = getAllFriendsUsers(user);
        return getAllOnlineUsers().stream().distinct().filter(friends::contains).toList();
    }

    /**
     * Get all user that share at least a same project as user from argument and
     */
    public List<UserResponse> getAllFriendsUsersOnline(Project project) {
        securityACLService.check(project, READ);
        //no need to make insterect because getAllOnlineUsers(project) contains only friends users
        return getAllOnlineUsers(project).stream().map(userMapper::map).toList();
    }

    public User regenerateKeys(User user) {
        user.generateKeys();
        return userRepository.save(user);
    }

    /**
     * Add the new domain with JSON data
     *
     * @param json New domain data
     * @return Response structure (created domain data,..)
     */
    public CommandResponse add(JsonObject json) {
        synchronized (this.getClass()) {
            UserResponse currentUser = currentUserService.getCurrentUser();
            securityACLService.checkUser(currentUser);
            if (!json.containsKey("user")) {
                json.put("user", currentUser.id());
                json.put("origin", "ADMINISTRATOR");
            }
            Account account = new Account(json.getJSONAttrStr("username"), json.getJSONAttrStr("lastname"),
                json.getJSONAttrStr("firstname"), json.getJSONAttrStr("password"), json.getJSONAttrStr("email"), true,
                json.getJSONAttrBoolean("isDeveloper", false), json.getJSONAttrStr("language").toLowerCase(),
                List.of(json.getJSONAttrStr("role").substring(5)));

            String iamId = accountService.createAccount(account);
            json.put("reference", iamId);
            try {
                return executeCommand(new AddCommand(currentUser.id()), null, json);
            } catch (RuntimeException e) {
                log.error("User {} could not be saved, removing its IAM account", account.username(), e);
                accountService.deleteAfterFailedCreation(account.username());
                throw e;
            }
        }
    }

    /**
     * Update this domain with new data from json
     *
     * @param domain      Domain to update
     * @param jsonNewData New domain datas
     * @return Response structure (new domain data, old domain data..)
     */
    public CommandResponse update(CytomineDomain domain, JsonObject jsonNewData, Transaction transaction) {
        UserResponse currentUser = currentUserService.getCurrentUser();
        securityACLService.checkIsCreator((User) domain, currentUser);
        Account account = new Account(jsonNewData.getJSONAttrStr("username"), jsonNewData.getJSONAttrStr("lastname"),
            jsonNewData.getJSONAttrStr("firstname"), jsonNewData.getJSONAttrStr("password"),
            jsonNewData.getJSONAttrStr("email"), true, jsonNewData.getJSONAttrBoolean("isDeveloper", false),
            jsonNewData.getJSONAttrStr("language").toLowerCase(),
            List.of(jsonNewData.getJSONAttrStr("role").substring(5)));
        accountService.update(account);
        return executeCommand(new EditCommand(currentUser.id(), null), domain, jsonNewData);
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
    // TODO IAM: refactor. ADMIN ROLE can delete IAM account (and delete the underlying Cytomine user from the cache)
    public CommandResponse delete(CytomineDomain domain, Transaction transaction, Task task, boolean printMessage) {
        UserResponse currentUser = currentUserService.getCurrentUser();
        securityACLService.checkAdmin(currentUser);
        securityACLService.checkIsSameUser((User) domain, currentUser);
        Command c = new DeleteCommand(currentUser.id(), transaction);
        accountService.delete(((User) domain).getUsername());
        return executeCommand(c, domain, null);
    }

    @Override
    public Class currentDomain() {
        return User.class;
    }

    @Override
    public CytomineDomain createFromJSON(JsonObject json) {
        return new User().buildDomainFromJson(json, getEntityManager());
    }

    @Override
    public List<String> getStringParamsI18n(CytomineDomain domain) {
        User user = (User) domain;
        return Arrays.asList(String.valueOf(user.getId()), user.getUsername());
    }

    public void checkDoNotAlreadyExist(CytomineDomain domain) {
        User user = (User) domain;
        if (user.getUsername() == null) {
            throw new WrongArgumentException("Username is not set");
        }
        Optional<User> userWithSameUsername = userRepository.findByUsernameLikeIgnoreCase(user.getUsername());
        if (userWithSameUsername.isPresent() && !Objects.equals(userWithSameUsername.get().getId(), user.getId())) {
            throw new AlreadyExistException("User " + user.getUsername() + " already exist!");
        }
    }

    @Override
    protected void beforeDelete(CytomineDomain domain) {
        long userId = domain.getId();
        commandHistoryRepository.deleteAllByUserId(userId);
        redoStackItemRepository.deleteAllByUserId(userId);
        undoStackItemRepository.deleteAllByUserId(userId);
        commandRepository.deleteAllByUserId(userId);
    }

    protected void afterAdd(CytomineDomain domain, CommandResponse response) {
        User user = (User) domain;
        if (user.getPublicKey() == null || user.getPrivateKey() == null) {
            user.generateKeys();
            userRepository.save(user);
        }
        SecRole userRole = secRoleRepository.getUser();
        if (secSecUserSecRoleRepository.findBySecUserAndSecRole(user, userRole).isEmpty()) {
            secSecUserSecRoleRepository.insertUserRole(user.getId(), userRole.getId());
        }

        storageService.initUserStorage(domain.getId());
    }

    @Override
    public CytomineDomain retrieve(JsonObject json) {
        return userRepository.findById(json.getJSONAttrLong("id"))
            .orElseThrow(() -> new ObjectNotFoundException("User", json.toJsonString()));
    }

    public void deleteDependencies(CytomineDomain domain, Transaction transaction, Task task) {
        deleteDependentAnnotationTerm((User) domain, transaction, task);
        deleteDependentImageInstance((User) domain, transaction, task);
        deleteDependentOntology((User) domain);
        deleteDependentReviewedAnnotation((User) domain, transaction, task);
        deleteDependentSecUserSecRole((User) domain, transaction, task);
        deleteDependentAbstractImage((User) domain, transaction, task);
        deleteDependentUserAnnotation((User) domain, transaction, task);
        deleteDependentUploadedFile((User) domain, transaction, task);
        deleteDependentStorage((User) domain, transaction, task);
        deleteDependentAnnotationIndex((User) domain, transaction, task);
        deleteDependentNestedImageInstance((User) domain, transaction, task);
        deleteDependentProjectDefaultLayer((User) domain, transaction, task);
        deleteDependentProjectRepresentativeUser((User) domain, transaction, task);
    }

    public void deleteDependentAnnotationTerm(User user, Transaction transaction, Task task) {
        if (user instanceof User) {
            for (AnnotationTerm annotationTerm : annotationTermRepository.findAllByUser(user)) {
                annotationTermService.delete(annotationTerm, transaction, task, false);
            }
        }
    }

    public void deleteDependentImageInstance(User user, Transaction transaction, Task task) {
        if (user instanceof User) {
            for (ImageInstance imageInstance : imageInstanceRepository.findAllByUserId(user.getId())) {
                imageInstanceService.delete(imageInstance, transaction, task, false);
            }
        }
    }

    public void deleteDependentOntology(User user) {
        if (user instanceof User) {
            for (OntologyLight ontology : springPageCrawler.getAllPages(
                pageable -> ontologyHttpContract.getAllLightForUser(user.getId(), pageable))) {
                ontologyHttpContract.delete(ontology.id());
            }
        }
    }

    public void deleteDependentReviewedAnnotation(User user, Transaction transaction, Task task) {
        if (user instanceof User) {
            for (ReviewedAnnotation reviewedAnnotation : reviewedAnnotationRepository.findAllByUserId(user.getId())) {
                reviewedAnnotationService.delete(reviewedAnnotation, transaction, null, false);
            }
        }
    }

    public void deleteDependentSecUserSecRole(User user, Transaction transaction, Task task) {
        for (SecUserSecRole secSecUserSecRole : secSecUserSecRoleRepository.findAllBySecUser(user)) {
            userRoleHttpContract.delete(secSecUserSecRole.getId());
        }
    }

    public void deleteDependentAbstractImage(User user, Transaction transaction, Task task) {
        //:to do implemented this ? allow this or not ?
    }

    public void deleteDependentUserAnnotation(User user, Transaction transaction, Task task) {
        if (user instanceof User) {
            for (UserAnnotation userAnnotation : userAnnotationRepository.findAllByUserId(user.getId())) {
                userAnnotationService.delete(userAnnotation, transaction, null, false);
            }
        }
    }

    public void deleteDependentUploadedFile(User user, Transaction transaction, Task task) {
        if (user instanceof User) {
            uploadedFileRepository.deleteAllByUserId(user.getId());
        }
    }

    public void deleteDependentStorage(User user, Transaction transaction, Task task) {
        for (Storage storage : storageRepository.findAllByUserId(user.getId())) {
            if (uploadedFileRepository.countByStorage(storage) > 0) {
                throw new ConstraintException(
                    "Storage contains data, cannot delete user. Remove or assign storage to an another user first");
            } else {
                storageService.delete(storage, transaction, null, false);
            }
        }
    }

    public void deleteDependentAnnotationIndex(User user, Transaction transaction, Task task) {
        annotationIndexRepository.deleteAllByUser(user);
    }

    public void deleteDependentNestedImageInstance(User user, Transaction transaction, Task task) {
        nestedImageInstanceRepository.deleteAllByUserId(user.getId());
    }

    public void deleteDependentProjectDefaultLayer(User user, Transaction transaction, Task task) {
        if (user instanceof User) {
            for (ProjectDefaultLayer projectDefaultLayer : projectDefaultLayerRepository.findAllByUser(user)) {
                projectDefaultLayerService.delete(projectDefaultLayer, transaction, null, false);
            }
        }
    }

    public void deleteDependentProjectRepresentativeUser(User user, Transaction transaction, Task task) {
        if (user instanceof User) {
            for (ProjectRepresentativeUser projectRepresentativeUser :
                projectRepresentativeUserRepository.findAllByUserId(
                    user.getId())) {
                projectRepresentativeUserService.delete(projectRepresentativeUser, transaction, null, false);
            }
        }
    }
}
