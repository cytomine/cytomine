package be.cytomine.service.appengine;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.cytomine.common.exceptions.AppEngineException;
import org.cytomine.common.exceptions.WrongArgumentException;
import org.cytomine.common.mapper.BaseMapperImpl;
import org.cytomine.common.repository.model.command.payload.response.UserResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.locationtech.jts.geom.Geometry;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;

import be.cytomine.domain.annotation.AnnotationLayer;
import be.cytomine.domain.appengine.CropOffset;
import be.cytomine.domain.appengine.TaskRun;
import be.cytomine.domain.appengine.TaskRunEvent;
import be.cytomine.domain.appengine.TaskRunEventCode;
import be.cytomine.domain.appengine.TaskRunLayer;
import be.cytomine.domain.ontology.UserAnnotation;
import be.cytomine.domain.project.Project;
import be.cytomine.domain.security.User;
import be.cytomine.dto.appengine.task.TaskRunValue;
import be.cytomine.dto.appengine.task.output.CollectionOutput;
import be.cytomine.dto.appengine.task.output.GeometryOutput;
import be.cytomine.mapper.RoleMapperImpl;
import be.cytomine.mapper.UserMapperImpl;
import be.cytomine.repository.appengine.TaskRunLayerRepository;
import be.cytomine.repository.appengine.TaskRunRepository;
import be.cytomine.service.CurrentRoleService;
import be.cytomine.service.CurrentUserService;
import be.cytomine.service.annotation.AnnotationLayerService;
import be.cytomine.service.annotation.AnnotationService;
import be.cytomine.service.ontology.UserAnnotationService;
import be.cytomine.service.project.ProjectService;
import be.cytomine.service.security.SecurityACLService;
import be.cytomine.service.utils.GeometryService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.acls.domain.BasePermission.READ;

@ExtendWith(MockitoExtension.class)
public class TaskRunServiceTest {
    private final UserMapperImpl userMapper = userMapper();
    @Mock
    private AnnotationService annotationService;
    @Mock
    private AnnotationLayerService annotationLayerService;
    @Mock
    private AppEngineService appEngineService;
    @Mock
    private CurrentUserService currentUserService;
    @Mock
    private GeometryService geometryService;
    @Mock
    private ProjectService projectService;
    @Mock
    private SecurityACLService securityACLService;
    @Mock
    private TaskRunRepository taskRunRepository;
    @Mock
    private TaskRunLayerRepository taskRunLayerRepository;
    @Mock
    private AsyncService asyncService;
    @Mock
    private UserAnnotationService userAnnotationService;
    @Mock
    private TaskRunEventService taskRunEventService;
    @Mock
    private CurrentRoleService currentRoleService;
    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();
    @InjectMocks
    private TaskRunService taskRunService;

    private static UserMapperImpl userMapper() {
        RoleMapperImpl roleMapper = new RoleMapperImpl();
        ReflectionTestUtils.setField(roleMapper, "baseMapper", new BaseMapperImpl());

        UserMapperImpl mapper = new UserMapperImpl();
        ReflectionTestUtils.setField(mapper, "baseMapper", new BaseMapperImpl());
        ReflectionTestUtils.setField(mapper, "roleMapper", roleMapper);
        return mapper;
    }

    @DisplayName("Successfully create annotations from geometry array output")
    @Test
    public void shouldCreateAnnotationsFromGeometryArrayOutput() throws JsonProcessingException {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();

        String geoJson1 = "{\"type\":\"Point\",\"coordinates\":[1.0,2.0]}";
        String geoJson2 = "{\"type\":\"Point\",\"coordinates\":[3.0,4.0]}";

        Geometry inputGeometry1 = mock(Geometry.class);
        Geometry inputGeometry2 = mock(Geometry.class);

        CollectionOutput.IndexedTaskRunOutput geoItem1 = new CollectionOutput.IndexedTaskRunOutput(
            new GeometryOutput(null, null, null, inputGeometry1),
            0
        );
        CollectionOutput.IndexedTaskRunOutput geoItem2 = new CollectionOutput.IndexedTaskRunOutput(
            new GeometryOutput(null, null, null, inputGeometry2),
            1
        );

        CollectionOutput nestedGeo1 = new CollectionOutput(
            taskRunId,
            "input",
            "ARRAY",
            List.of(geoItem1),
            "GEOMETRY"
        );
        CollectionOutput nestedGeo2 = new CollectionOutput(
            taskRunId,
            "input",
            "ARRAY",
            List.of(geoItem2),
            "GEOMETRY"
        );

        CollectionOutput.IndexedTaskRunOutput arrayItem1 = new CollectionOutput.IndexedTaskRunOutput(
            nestedGeo1,
            0
        );
        CollectionOutput.IndexedTaskRunOutput arrayItem2 = new CollectionOutput.IndexedTaskRunOutput(
            nestedGeo2,
            1
        );

        CollectionOutput collectionOutput = new CollectionOutput(
            taskRunId,
            "input",
            "ARRAY",
            List.of(arrayItem1, arrayItem2),
            "ARRAY"
        );

        TaskRunValue geometryArrayValue = new TaskRunValue(
            taskRunId,
            "input",
            "ARRAY",
            List.of(
                Map.of("value", geoJson1),
                Map.of("value", geoJson2)
            ),
            "GEOMETRY"
        );

        List<TaskRunValue> outputs = List.of(geometryArrayValue);
        String outputsJson = objectMapper.writeValueAsString(outputs);

        String taskRunJson = """
                {
                    "task": {
                        "name": "test-task",
                        "version": "1.0"
                    }
                }
            """;

        TaskRun taskRun = new TaskRun();
        User currentUser = new User();
        Project project = new Project();
        TaskRunLayer taskRunLayer = new TaskRunLayer();
        taskRunLayer.setParameterName("input");
        taskRunLayer.setOffsets(List.of(new CropOffset(0, 0)));
        AnnotationLayer annotationLayer = new AnnotationLayer();
        UserResponse userResponse = userMapper.map(currentUser);
        doNothing().when(securityACLService).checkUser(userResponse);
        doNothing().when(securityACLService).check(project, READ);
        doNothing().when(securityACLService).checkIsNotReadOnly(project);
        when(annotationLayerService.createLayerName(any(), any(), any())).thenReturn("layer-name");
        when(annotationLayerService.createAnnotationLayer("layer-name")).thenReturn(annotationLayer);
        when(appEngineService.get("task-runs/" + taskRunId + "/outputs")).thenReturn(outputsJson);
        when(appEngineService.get("task-runs/" + taskRunId)).thenReturn(taskRunJson);
        when(appEngineService.getTaskRunOutputs(taskRunId)).thenReturn(List.of(collectionOutput));
        when(currentUserService.getCurrentUser()).thenReturn(userResponse);
        when(currentUserService.getCurrentUserOld()).thenReturn(currentUser);
        when(geometryService.addOffset(
            any(Geometry.class),
            anyInt(),
            anyInt()
        )).thenReturn(Optional.of(mock(Geometry.class)));
        when(projectService.get(projectId)).thenReturn(project);
        when(taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId)).thenReturn(Optional.of(taskRun));
        when(taskRunLayerRepository.findAllByTaskRunAndImage(any(), any())).thenReturn(Set.of(taskRunLayer));

        String result = taskRunService.getOutputs(projectId, taskRunId);

        assertEquals(outputsJson, result);
        verify(annotationService, times(2)).createAnnotation(eq(annotationLayer), any(String.class));
        verify(asyncService, times(1))
            .launchImageAdditionJob(ArgumentMatchers.any(), eq(projectId), eq(currentUser), eq(taskRun));
    }

    @DisplayName("Successfully create annotations from nested geometry array output")
    @Test
    public void shouldCreateAnnotationsFromNestedGeometryArrayOutput() throws JsonProcessingException {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();

        String geoJson1 = "{\"type\":\"Point\",\"coordinates\":[1.0,2.0]}";
        String geoJson2 = "{\"type\":\"Point\",\"coordinates\":[3.0,4.0]}";

        Geometry inputGeometry1 = mock(Geometry.class);
        Geometry inputGeometry2 = mock(Geometry.class);

        CollectionOutput nestedGeo1 = new CollectionOutput(
            taskRunId, "inner", "ARRAY",
            List.of(new CollectionOutput.IndexedTaskRunOutput(
                new GeometryOutput(taskRunId, "inner", "GEOMETRY", inputGeometry1),
                0

            )),
            "GEOMETRY"
        );
        CollectionOutput nestedGeo2 = new CollectionOutput(
            taskRunId, "inner", "ARRAY",
            List.of(new CollectionOutput.IndexedTaskRunOutput(
                new GeometryOutput(taskRunId, "inner", "GEOMETRY", inputGeometry2),
                1
            )),
            "GEOMETRY"
        );

        CollectionOutput innerArray = new CollectionOutput(
            taskRunId, "inner", "ARRAY",
            List.of(
                new CollectionOutput.IndexedTaskRunOutput(nestedGeo1, 0),
                new CollectionOutput.IndexedTaskRunOutput(nestedGeo2, 1)
            ),
            "ARRAY"
        );

        CollectionOutput outerArray = new CollectionOutput(
            taskRunId, "outer", "ARRAY",
            List.of(new CollectionOutput.IndexedTaskRunOutput(innerArray, 0)),
            "ARRAY"
        );

        TaskRunValue outerArrayValue = new TaskRunValue(
            taskRunId,
            "outer",
            "ARRAY",
            List.of(new TaskRunValue(
                taskRunId, "inner", "ARRAY",
                List.of(
                    Map.of("value", geoJson1),
                    Map.of("value", geoJson2)
                ),
                "GEOMETRY"
            )),
            "ARRAY"
        );

        List<TaskRunValue> outputs = List.of(outerArrayValue);
        String outputsJson = objectMapper.writeValueAsString(outputs);

        String taskRunJson = """
                {
                    "task": {
                        "name": "my-task",
                        "version": "1.0"
                    }
                }
            """;

        TaskRun taskRun = new TaskRun();
        User currentUser = new User();
        Project project = new Project();

        TaskRunLayer taskRunLayer = new TaskRunLayer();
        taskRunLayer.setParameterName("outer");
        taskRunLayer.getOffsets().add(new CropOffset(0, 0));

        AnnotationLayer annotationLayer = new AnnotationLayer();
        UserResponse userResponse = userMapper.map(currentUser);
        doNothing().when(securityACLService).checkUser(userResponse);
        doNothing().when(securityACLService).check(project, READ);
        doNothing().when(securityACLService).checkIsNotReadOnly(project);
        when(currentUserService.getCurrentUser()).thenReturn(userResponse);
        when(currentUserService.getCurrentUserOld()).thenReturn(currentUser);
        when(annotationLayerService.createLayerName(any(), any(), any())).thenReturn("layer-name");
        when(annotationLayerService.createAnnotationLayer("layer-name")).thenReturn(annotationLayer);
        when(appEngineService.get("task-runs/" + taskRunId + "/outputs")).thenReturn(outputsJson);
        when(appEngineService.get("task-runs/" + taskRunId)).thenReturn(taskRunJson);
        when(appEngineService.getTaskRunOutputs(taskRunId)).thenReturn(List.of(outerArray));
        when(projectService.get(projectId)).thenReturn(project);
        when(taskRunLayerRepository.findAllByTaskRunAndImage(any(), any())).thenReturn(Set.of(taskRunLayer));
        when(taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId)).thenReturn(Optional.of(taskRun));

        Geometry outputGeometry1 = mock(Geometry.class);
        Geometry outputGeometry2 = mock(Geometry.class);
        when(geometryService.addOffset(any(Geometry.class), eq(0), eq(0)))
            .thenReturn(Optional.of(outputGeometry1))
            .thenReturn(Optional.of(outputGeometry2));

        String result = taskRunService.getOutputs(projectId, taskRunId);

        assertEquals(outputsJson, result);
        verify(annotationService, times(2)).createAnnotation(eq(annotationLayer), any(String.class));
        verify(asyncService, times(1)).launchImageAdditionJob(
            ArgumentMatchers.any(), eq(projectId), eq(currentUser), eq(taskRun)
        );
        verify(taskRunEventService).record(taskRun, TaskRunEventCode.RESULTS_IMPORTED, Map.of("name", "outer"));
    }

    @DisplayName("Successfully call provisionCollectionItem for each annotation in a geometry array")
    @Test
    public void shouldProvisionGeometryArrayForEachAnnotation() throws JsonProcessingException {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();

        JsonNode json = objectMapper.readTree("""
            {
                "parameterName": "test-parameter",
                "type": {
                    "id": "array",
                    "subType": { "id": "geometry" }
                },
                "value": {
                    "ids": [1, 2],
                    "type": "annotation"
                }
            }
            """);

        User currentUser = new User();
        Project project = new Project();
        TaskRun taskRun = new TaskRun();

        UserAnnotation annotation1 = new UserAnnotation();
        annotation1.setWktLocation("POINT(1 2)");
        UserAnnotation annotation2 = new UserAnnotation();
        annotation2.setWktLocation("POINT(3 4)");

        String geoJson1 = "{\"type\":\"Point\",\"coordinates\":[1.0,2.0]}";
        String geoJson2 = "{\"type\":\"Point\",\"coordinates\":[3.0,4.0]}";
        UserResponse userResponse = userMapper.map(currentUser);
        doNothing().when(securityACLService).checkUser(userResponse);
        doNothing().when(securityACLService).check(project, READ);
        doNothing().when(securityACLService).checkIsNotReadOnly(project);
        when(currentUserService.getCurrentUser()).thenReturn(userResponse);
        when(projectService.get(projectId)).thenReturn(project);
        when(taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId)).thenReturn(Optional.of(taskRun));
        when(userAnnotationService.get(1L)).thenReturn(annotation1);
        when(userAnnotationService.get(2L)).thenReturn(annotation2);
        when(geometryService.wktToGeoJson("POINT(1 2)")).thenReturn(geoJson1);
        when(geometryService.wktToGeoJson("POINT(3 4)")).thenReturn(geoJson2);
        when(appEngineService.putWithParams(any(), any(), any(), any()))
            .thenReturn("{\"index\":0}")
            .thenReturn("{\"index\":1}");

        String result = taskRunService.provisionTaskRun(json, projectId, taskRunId, "test-parameter");

        verify(appEngineService, times(2)).putWithParams(any(), any(), any(), any());
        JsonNode resultNode = objectMapper.readTree(result);
        assertTrue(resultNode.isArray());
        assertEquals(2, resultNode.size());
    }

    private void givenAccess(Long projectId, UUID taskRunId, TaskRun taskRun, boolean writeAccess) {
        User currentUser = new User();
        Project project = new Project();
        UserResponse userResponse = userMapper.map(currentUser);
        doNothing().when(securityACLService).checkUser(userResponse);
        doNothing().when(securityACLService).check(project, READ);
        if (writeAccess) {
            doNothing().when(securityACLService).checkIsNotReadOnly(project);
        }
        when(currentUserService.getCurrentUser()).thenReturn(userResponse);
        when(projectService.get(projectId)).thenReturn(project);
        when(taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId)).thenReturn(Optional.of(taskRun));
    }

    @DisplayName("Record the failure and cancel the run when an input annotation does not exist")
    @Test
    public void provisionShouldFailAndCancelWhenAnnotationIsMissing() throws JsonProcessingException {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();
        TaskRun taskRun = new TaskRun();
        givenAccess(projectId, taskRunId, taskRun, true);
        when(userAnnotationService.get(42L)).thenReturn(null);
        JsonNode json = objectMapper.readTree("""
            {
                "parameterName": "input",
                "type": { "id": "geometry" },
                "value": 42
            }
            """);

        assertThrows(
            WrongArgumentException.class,
            () -> taskRunService.provisionTaskRun(json, projectId, taskRunId, "input")
        );

        verify(taskRunEventService).record(
            eq(taskRun),
            eq(TaskRunEventCode.INPUT_PREPARATION_FAILED),
            eq(Map.of("name", "input", "reason", "ANNOTATION_NOT_FOUND")),
            argThat(details -> "InputPreparationException".equals(details.get("error")))
        );
        ArgumentCaptor<ObjectNode> cancel = ArgumentCaptor.forClass(ObjectNode.class);
        verify(appEngineService).post(
            eq("task-runs/" + taskRunId + "/state-actions"),
            cancel.capture(),
            eq(MediaType.APPLICATION_JSON)
        );
        assertEquals("FAILED", cancel.getValue().get("desired").asText());
        assertEquals("INPUT_PREPARATION_FAILED", cancel.getValue().get("reason").asText());
    }

    @DisplayName("Keep app engine validation errors without cancelling the run")
    @Test
    public void provisionShouldNotCancelOnAppEngineValidationError() throws JsonProcessingException {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();
        givenAccess(projectId, taskRunId, new TaskRun(), true);
        when(appEngineService.put(any(), any(), any()))
            .thenThrow(new AppEngineException("error from appengine", 400, "{}"));
        JsonNode json = objectMapper.readTree("""
            {
                "parameterName": "input",
                "type": { "id": "integer" },
                "value": 1
            }
            """);

        assertThrows(
            AppEngineException.class,
            () -> taskRunService.provisionTaskRun(json, projectId, taskRunId, "input")
        );

        verify(appEngineService, never()).post(any(), any(), any());
        verify(taskRunEventService, never()).record(any(), any(), any());
        verify(taskRunEventService, never()).record(any(), any(), any(), any());
    }

    @DisplayName("Merge app engine and core events in time order")
    @Test
    public void getEventsShouldMergeAndSortEvents() {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();
        TaskRun taskRun = new TaskRun();
        givenAccess(projectId, taskRunId, taskRun, false);
        when(appEngineService.get("task-runs/" + taskRunId + "/events")).thenReturn("""
            [
                {"createdAt": "2026-12-14T10:00:00Z", "level": "INFO", "code": "RUN_CREATED", "params": {}},
                {"createdAt": "2026-12-14T10:02:00Z", "level": "INFO", "code": "FINISHED", "params": {}}
            ]
            """);
        TaskRunEvent imported = new TaskRunEvent();
        imported.setCreatedAt(Instant.parse("2026-12-14T10:03:00Z"));
        imported.setLevel("INFO");
        imported.setCode(TaskRunEventCode.RESULTS_IMPORTED);
        imported.setParams(Map.of("name", "output"));
        TaskRunEvent failed = new TaskRunEvent();
        failed.setCreatedAt(Instant.parse("2026-12-14T10:01:00Z"));
        failed.setLevel("ERROR");
        failed.setCode(TaskRunEventCode.INPUT_PREPARATION_FAILED);
        failed.setParams(Map.of("name", "input", "reason", "UNKNOWN"));
        when(taskRunEventService.getEvents(taskRun)).thenReturn(List.of(imported, failed));

        ArrayNode events = taskRunService.getEvents(projectId, taskRunId);

        assertEquals(4, events.size());
        assertEquals("RUN_CREATED", events.get(0).get("code").asText());
        assertEquals("app-engine", events.get(0).get("source").asText());
        assertEquals("INPUT_PREPARATION_FAILED", events.get(1).get("code").asText());
        assertEquals("core", events.get(1).get("source").asText());
        assertEquals("FINISHED", events.get(2).get("code").asText());
        assertEquals("RESULTS_IMPORTED", events.get(3).get("code").asText());
        assertEquals("output", events.get(3).get("params").get("name").asText());
        assertTrue(events.get(1).path("details").isMissingNode());
    }

    @DisplayName("Include internal details in the events only for admins")
    @Test
    public void getEventsShouldIncludeDetailsForAdmins() {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();
        TaskRun taskRun = new TaskRun();
        givenAccess(projectId, taskRunId, taskRun, false);
        when(currentRoleService.isAdminByNow(any())).thenReturn(true);
        when(appEngineService.get("task-runs/" + taskRunId + "/events?includeDetails=true")).thenReturn("""
            [
                {"createdAt": "2026-12-14T10:00:00Z", "level": "ERROR", "code": "IMAGE_PULL_FAILED",
                 "params": {}, "details": {"reason": "ImagePullBackOff"}}
            ]
            """);
        TaskRunEvent failed = new TaskRunEvent();
        failed.setCreatedAt(Instant.parse("2026-12-14T10:01:00Z"));
        failed.setLevel("ERROR");
        failed.setCode(TaskRunEventCode.RESULTS_IMPORT_FAILED);
        failed.setParams(Map.of("name", "output"));
        failed.setDetails(Map.of("error", "IllegalStateException"));
        when(taskRunEventService.getEvents(taskRun)).thenReturn(List.of(failed));

        ArrayNode events = taskRunService.getEvents(projectId, taskRunId);

        assertEquals("ImagePullBackOff", events.get(0).get("details").get("reason").asText());
        assertEquals("IllegalStateException", events.get(1).get("details").get("error").asText());
    }

    @DisplayName("Return core events when app engine events cannot be read")
    @Test
    public void getEventsShouldReturnCoreEventsWhenAppEngineFails() {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();
        TaskRun taskRun = new TaskRun();
        givenAccess(projectId, taskRunId, taskRun, false);
        when(appEngineService.get("task-runs/" + taskRunId + "/events"))
            .thenThrow(new ResourceAccessException("connection refused"));
        TaskRunEvent unavailable = new TaskRunEvent();
        unavailable.setCreatedAt(Instant.now());
        unavailable.setLevel("ERROR");
        unavailable.setCode(TaskRunEventCode.APP_ENGINE_UNAVAILABLE);
        when(taskRunEventService.getEvents(taskRun)).thenReturn(List.of(unavailable));

        ArrayNode events = taskRunService.getEvents(projectId, taskRunId);

        assertEquals(1, events.size());
        assertEquals("APP_ENGINE_UNAVAILABLE", events.get(0).get("code").asText());
    }

    @DisplayName("Return unavailable logs instead of an error when app engine cannot be reached")
    @Test
    public void getLogsShouldBeUnavailableWhenAppEngineFails() {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();
        givenAccess(projectId, taskRunId, new TaskRun(), false);
        when(appEngineService.get("task-runs/" + taskRunId + "/logs?tail=100"))
            .thenThrow(new ResourceAccessException("connection refused"));

        ObjectNode logs = taskRunService.getLogs(projectId, taskRunId, 100);

        assertFalse(logs.get("available").asBoolean());
        assertEquals("", logs.get("content").asText());
    }

    @DisplayName("Return the app output from app engine")
    @Test
    public void getLogsShouldReturnAppOutput() {
        Long projectId = 1L;
        UUID taskRunId = UUID.randomUUID();
        givenAccess(projectId, taskRunId, new TaskRun(), false);
        when(appEngineService.get("task-runs/" + taskRunId + "/logs"))
            .thenReturn("{\"available\": true, \"content\": \"hello\"}");

        ObjectNode logs = taskRunService.getLogs(projectId, taskRunId, null);

        assertTrue(logs.get("available").asBoolean());
        assertEquals("hello", logs.get("content").asText());
    }
}
