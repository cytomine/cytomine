package be.cytomine.controller.stats;

import java.util.Date;
import java.util.List;

import jakarta.persistence.EntityManager;
import org.apache.commons.lang3.time.DateUtils;
import org.cytomine.common.PostGisTestConfiguration;
import org.cytomine.common.repository.http.StatsHttpContract;
import org.cytomine.common.repository.http.TermRelationHttpContract;
import org.cytomine.common.repository.model.command.payload.response.UserResponse;
import org.cytomine.common.repository.model.stat.payload.FlatStatUserTerm;
import org.cytomine.common.repository.model.stat.payload.StatPerTermAndImage;
import org.cytomine.common.repository.model.stat.payload.StatTerm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import be.cytomine.BasicInstanceBuilder;
import be.cytomine.CytomineCoreApplication;
import be.cytomine.config.MockedUser;
import be.cytomine.config.MongoTestConfiguration;
import be.cytomine.config.WiremockRepository;
import be.cytomine.domain.image.ImageInstance;
import be.cytomine.domain.ontology.AnnotationDomain;
import be.cytomine.domain.ontology.AnnotationTerm;
import be.cytomine.domain.ontology.ReviewedAnnotation;
import be.cytomine.domain.ontology.Term;
import be.cytomine.domain.ontology.UserAnnotation;
import be.cytomine.domain.project.Project;
import be.cytomine.domain.security.User;
import be.cytomine.domain.social.AnnotationAction;
import be.cytomine.domain.social.PersistentImageConsultation;
import be.cytomine.domain.social.PersistentProjectConnection;
import be.cytomine.repositorynosql.social.LastConnectionRepository;
import be.cytomine.repositorynosql.social.LastUserPositionRepository;
import be.cytomine.repositorynosql.social.PersistentConnectionRepository;
import be.cytomine.repositorynosql.social.PersistentImageConsultationRepository;
import be.cytomine.repositorynosql.social.PersistentProjectConnectionRepository;
import be.cytomine.repositorynosql.social.PersistentUserPositionRepository;
import be.cytomine.repositorynosql.social.ProjectConnectionRepository;
import be.cytomine.service.social.AnnotationActionService;
import be.cytomine.service.social.ImageConsultationService;
import be.cytomine.service.social.ProjectConnectionService;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = CytomineCoreApplication.class)
@AutoConfigureMockMvc
@WithMockUser(authorities = "ROLE_SUPER_ADMIN", username = "superadmin")
@Import({MongoTestConfiguration.class, PostGisTestConfiguration.class, WiremockRepository.class})
@Transactional
@MockedUser
public class StatsResourceTests {

    @Autowired
    private BasicInstanceBuilder builder;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ImageConsultationService imageConsultationService;

    @Autowired
    private ProjectConnectionService projectConnectionService;

    @Autowired
    private PersistentConnectionRepository persistentConnectionRepository;

    @Autowired
    private LastConnectionRepository lastConnectionRepository;

    @Autowired
    private PersistentImageConsultationRepository persistentImageConsultationRepository;

    @Autowired
    private PersistentProjectConnectionRepository persistentProjectConnectionRepository;

    @Autowired
    private ProjectConnectionRepository projectConnectionRepository;

    @Autowired
    private PersistentUserPositionRepository persistentUserPositionRepository;

    @Autowired
    private LastUserPositionRepository lastUserPositionRepository;

    @Autowired
    private AnnotationActionService annotationActionService;

    @Autowired
    private MockMvc restStatsControllerMockMvc;

    @Autowired
    private WiremockRepository wiremockRepository;

    @MockitoBean
    private StatsHttpContract statsHttpContract;

    @MockitoBean
    private TermRelationHttpContract termRelationHttpContract;

    @BeforeEach
    public void init() {
        persistentConnectionRepository.deleteAll();
        lastConnectionRepository.deleteAll();
        persistentImageConsultationRepository.deleteAll();
        persistentProjectConnectionRepository.deleteAll();
        projectConnectionRepository.deleteAll();
        lastUserPositionRepository.deleteAll();
        persistentUserPositionRepository.deleteAll();
    }

    PersistentProjectConnection givenAPersistentConnectionInProject(User user, Project project, Date created) {
        PersistentProjectConnection connection = projectConnectionService.add(
            user.getId(),
            project,
            "xxx",
            "linux",
            "chrome",
            "123",
            created
        );
        return connection;
    }

    PersistentImageConsultation givenAPersistentImageConsultation(
        User user,
        ImageInstance imageInstance,
        Date created
    ) {
        return imageConsultationService.add(user.getId(), imageInstance.getId(), "xxx", "mode", created);
    }

    AnnotationAction givenAPersistentAnnotationAction(
        Date creation,
        AnnotationDomain annotationDomain,
        User user,
        String action
    ) {
        return annotationActionService.add(
            annotationDomain,
            user.getId(),
            action,
            creation
        );
    }

    @Test
    void statsTerm() throws Exception {
        Project project = builder.givenAProject();
        long ontologyId = project.getOntology().getId();
        long projectId = project.getId();

        when(termRelationHttpContract.findAllByOntologyId(eq(ontologyId))).thenReturn(List.of());
        when(statsHttpContract.findAnnotationsPerTermByProject(eq(projectId), any(), any(), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(new StatTerm(0L, "No term", "#fff", 0))));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/term.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(1))));

        AnnotationTerm annotationTerm = builder.givenAnAnnotationTerm(builder.givenAUserAnnotation(project));
        entityManager.refresh(project.getOntology());

        Term term = annotationTerm.getTerm();
        when(statsHttpContract.findAnnotationsPerTermByProject(eq(projectId), any(), any(), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(
                new StatTerm(0L, "No term", "#fff", 0),
                new StatTerm(term.getId(), term.getName(), term.getColor(), 1)
            )));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/term.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(2))))
            .andExpect(jsonPath("$.collection[?(@.username=='" + term.getName() + "')].id").value(
                term.getId().intValue()))
            .andExpect(jsonPath("$.collection[?(@.username=='" + term.getName() + "')].value").value(1))
            .andExpect(jsonPath("$.collection[?(@.key=='" + term.getName() + "')].value").value(1));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/term.json", project.getId())
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -10).getTime()))
                .param("endDate", String.valueOf(new Date().getTime())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(2))));
    }

    @Test
    void statsUser() throws Exception {
        Project project = builder.givenAProject();
        builder.addUserToProject(project, "superadmin");
        UserAnnotation annotation1 = builder.givenAUserAnnotation(project);
        annotation1.setCreated(DateUtils.addDays(new Date(), -1));
        builder.persistAndReturn(annotation1);
        entityManager.refresh(annotation1);
        UserAnnotation annotation2 = builder.givenAUserAnnotation(project);
        annotation2.setCreated(DateUtils.addDays(new Date(), -1));
        builder.persistAndReturn(annotation2);

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/user.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(1))))
            .andExpect(jsonPath("$.collection[0].id").value((int) builder.givenSuperAdmin().id()))
            .andExpect(jsonPath("$.collection[0].value").value(2));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/user.json", project.getId())
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -20).getTime()))
                .param("endDate", String.valueOf(DateUtils.addDays(new Date(), -10).getTime())))
            .andExpect(status().isOk());
    }

    @Test
    void statsTermSlide() throws Exception {
        Project project = builder.givenAProject();

        when(statsHttpContract.findTermsByProject(eq(project.getId()), any(), any(), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(new StatTerm(0L, "No term", "#fff", 0))));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/termslide.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(1))));

        Term term = builder.givenATerm(project.getOntology());

        when(statsHttpContract.findTermsByProject(eq(project.getId()), any(), any(), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(
                new StatTerm(0L, "No term", "#fff", 0),
                new StatTerm(term.getId(), term.getName(), term.getColor(), 2)
            )));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/termslide.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(2))))
            .andExpect(jsonPath("$.collection[?(@.key=='" + term.getName() + "')].id").value(
                term.getId().intValue()))
            .andExpect(jsonPath("$.collection[?(@.key=='" + term.getName() + "')].value").value(2));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/termslide.json", project.getId())
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -20).getTime()))
                .param("endDate", String.valueOf(DateUtils.addDays(new Date(), -10).getTime())))
            .andExpect(status().isOk());
    }

    @Test
    void shouldReturnTermImageStatsPerProject() throws Exception {
        Project project = builder.givenAProject();

        when(statsHttpContract.findPerTermAndImageByProject(eq(project.getId()), any(), any(), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of()));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/termimage.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(0))));

        AnnotationTerm annotationTerm = builder.givenAnAnnotationTerm(builder.givenAUserAnnotation(project));
        entityManager.refresh(project.getOntology());

        ImageInstance imageInstance = annotationTerm.getUserAnnotation().getImage();
        when(statsHttpContract.findPerTermAndImageByProject(eq(project.getId()), any(), any(), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(
                new StatPerTermAndImage(imageInstance.getId(), annotationTerm.getTerm().getId(), 1)
            )));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/termimage.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(1))))
            .andExpect(jsonPath("$.collection[0].countAnnotations").value(1));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/termimage.json", project.getId())
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -20).getTime()))
                .param("endDate", String.valueOf(DateUtils.addDays(new Date(), -10).getTime())))
            .andExpect(status().isOk());
    }

    @Test
    void statsUderSlide() throws Exception {
        Project project = builder.givenAProject();
        builder.addUserToProject(project, "superadmin");

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/userslide.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(1))))
            .andExpect(jsonPath("$.collection[0].id").value(builder.givenSuperAdmin().id()))
            .andExpect(jsonPath("$.collection[0].key").value(builder.givenSuperAdmin().username()))
            .andExpect(jsonPath("$.collection[0].value").value(0));

        UserAnnotation annotation1 = builder.givenAUserAnnotation(project);
        annotation1.setCreated(DateUtils.addDays(new Date(), -1));
        builder.persistAndReturn(annotation1);
        UserAnnotation annotation2 = builder.givenAUserAnnotation(project);
        annotation2.setCreated(DateUtils.addDays(new Date(), -10));
        builder.persistAndReturn(annotation2);

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/userslide.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(1))))
            .andExpect(jsonPath("$.collection[0].id").value(builder.givenSuperAdmin().id()))
            .andExpect(jsonPath("$.collection[0].value").value(2));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/userslide.json", project.getId())
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -20).getTime()))
                .param("endDate", String.valueOf(DateUtils.addDays(new Date(), -10).getTime())))
            .andExpect(status().isOk());
    }

    @Test
    void statsUserAnnotation() throws Exception {
        Project project = builder.givenAProject();
        builder.addUserToProject(project, "superadmin");
        UserAnnotation annotation1 = builder.givenAUserAnnotation(project);
        annotation1.setCreated(DateUtils.addDays(new Date(), -1));
        Term sharedTerm = builder.givenATerm(project.getOntology());
        builder.givenAnAnnotationTerm(annotation1, sharedTerm);
        builder.persistAndReturn(annotation1);
        entityManager.refresh(annotation1);
        UserAnnotation annotation2 = builder.givenAUserAnnotation(project);
        annotation2.setCreated(DateUtils.addDays(new Date(), -1));
        builder.givenAnAnnotationTerm(annotation2, sharedTerm);
        builder.persistAndReturn(annotation2);
        entityManager.refresh(annotation2);

        UserResponse superAdmin = builder.givenSuperAdmin();
        when(statsHttpContract.findUserTermsByProject(eq(project.getId()), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(
                new FlatStatUserTerm(superAdmin.id(), superAdmin.username(),
                    new StatTerm(sharedTerm.getId(), sharedTerm.getName(), sharedTerm.getColor(), 2))
            )));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/userannotations.json", project.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(1))))
            .andExpect(jsonPath("$.collection[0].userId").value((int) superAdmin.id()))
            .andExpect(jsonPath("$.collection[0].terms[0].count").value(2));

    }

    @Test
    void statsUserAnnotationEvolution() throws Exception {
        Project project = builder.givenAProject();
        UserAnnotation annotation1 = builder.givenAUserAnnotation(project);
        annotation1.setCreated(DateUtils.addDays(new Date(), -1));
        builder.persistAndReturn(annotation1);
        UserAnnotation annotation2 = builder.givenAUserAnnotation(project);
        annotation2.setCreated(DateUtils.addDays(new Date(), -10));
        builder.persistAndReturn(annotation2);

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/annotationevolution.json", project.getId())
                .param("daysRange", "7")
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -18).getTime())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(3))));

        restStatsControllerMockMvc.perform(get("/api/project/{project}/stats/annotationevolution.json", project.getId())
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -20).getTime()))
                .param("endDate", String.valueOf(DateUtils.addDays(new Date(), -10).getTime())))
            .andExpect(status().isOk());
    }

    @Test
    void statsReviewedAnnotationEvolution() throws Exception {
        Project project = builder.givenAProject();
        ReviewedAnnotation annotation1 = builder.givenAReviewedAnnotation(project);
        annotation1.setCreated(DateUtils.addDays(new Date(), -1));
        builder.persistAndReturn(annotation1);
        ReviewedAnnotation annotation2 = builder.givenAReviewedAnnotation(project);
        annotation2.setCreated(DateUtils.addDays(new Date(), -10));
        builder.persistAndReturn(annotation2);

        restStatsControllerMockMvc.perform(get(
                "/api/project/{project}/stats/reviewedannotationevolution.json",
                project.getId()
            ))
            .andExpect(status().isOk());

        restStatsControllerMockMvc.perform(get(
                "/api/project/{project}/stats/reviewedannotationevolution.json",
                project.getId()
            )
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -20).getTime()))
                .param("endDate", String.valueOf(DateUtils.addDays(new Date(), -10).getTime())))
            .andExpect(status().isOk());
    }

    @Test
    void statsAnnotationTermByProject() throws Exception {
        Project project = builder.givenAProject();
        builder.addUserToProject(project, "superadmin");
        AnnotationTerm annotationTerm = builder.givenAnAnnotationTerm(builder.givenAUserAnnotation(project));
        entityManager.refresh(annotationTerm.getUserAnnotation());
        wiremockRepository.stubTerm(annotationTerm.getTerm());

        restStatsControllerMockMvc.perform(get("/api/term/{id}/project/stat.json", annotationTerm.getTerm().getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(1))))
            .andExpect(jsonPath("$.collection[0].username").value(project.getName()))
            .andExpect(jsonPath("$.collection[0].value").value(1L));
    }

    @Test
    void numberOfConnections() throws Exception {
        restStatsControllerMockMvc.perform(get("/api/total/project/connections.json"))
            .andExpect(status().isOk());
    }

    @Test
    void statsDomainCount() throws Exception {
        UserAnnotation annotation = builder.givenAUserAnnotation();

        restStatsControllerMockMvc.perform(get("/api/total/{domain}.json", annotation.getClass().getName()))
            .andExpect(status().isOk());
    }

    @Test
    void currentStats() throws Exception {
        restStatsControllerMockMvc.perform(get("/api/stats/currentStats.json"))
            .andExpect(status().isOk());
    }

    @Test
    void allGlobalStats() throws Exception {
        restStatsControllerMockMvc.perform(get("/api/stats/all.json"))
            .andExpect(status().isOk());
    }

    @Test
    void statsConnectionEvolution() throws Exception {
        Project project = builder.givenAProject();
        givenAPersistentConnectionInProject(
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            project,
            DateUtils.addDays(new Date(), -15)
        );
        givenAPersistentConnectionInProject(
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            project,
            DateUtils.addDays(new Date(), -15)
        );
        givenAPersistentConnectionInProject(
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            project,
            DateUtils.addDays(new Date(), -5)
        );

        restStatsControllerMockMvc.perform(get(
                "/api/project/{project}/stats/connectionsevolution.json",
                project.getId()
            )
                .param("daysRange", "7")
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -18).getTime())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(3))));
    }

    @Test
    void statsImageConsultationEvolution() throws Exception {
        Project project = builder.givenAProject();
        ImageInstance imageInstance = builder.givenAnImageInstance(project);
        givenAPersistentImageConsultation(
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            imageInstance,
            DateUtils.addDays(new Date(), -15)
        );
        givenAPersistentImageConsultation(
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            imageInstance,
            DateUtils.addDays(new Date(), -15)
        );
        givenAPersistentImageConsultation(
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            imageInstance,
            DateUtils.addDays(new Date(), -5)
        );

        restStatsControllerMockMvc.perform(get(
                "/api/project/{project}/stats/imageconsultationsevolution.json",
                project.getId()
            )
                .param("daysRange", "7")
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -18).getTime())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(3))));
    }

    @Test
    void shouldReturnAnnotationActionEvolutionStatsForProject() throws Exception {
        Project project = builder.givenAProject();
        AnnotationDomain annotation = builder.givenAUserAnnotation(project);
        givenAPersistentAnnotationAction(
            DateUtils.addDays(new Date(), -15),
            annotation,
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            "select"
        );
        givenAPersistentAnnotationAction(
            DateUtils.addDays(new Date(), -15),
            annotation,
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            "move"
        );
        givenAPersistentAnnotationAction(
            DateUtils.addDays(new Date(), -15),
            annotation,
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            "select"
        );
        givenAPersistentAnnotationAction(
            DateUtils.addDays(new Date(), -5),
            annotation,
            builder.getUserEntity(builder.givenSuperAdmin().username()),
            "select"
        );

        restStatsControllerMockMvc.perform(get(
                "/api/project/{project}/stats/annotationactionsevolution.json",
                project.getId()
            )
                .param("daysRange", "7")
                .param("startDate", String.valueOf(DateUtils.addDays(new Date(), -18).getTime())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collection", hasSize(equalTo(3))));
    }
}
