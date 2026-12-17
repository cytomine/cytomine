package be.cytomine.appengine.controller;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import be.cytomine.appengine.controllers.TaskRunController;
import be.cytomine.appengine.dto.inputs.task.State;
import be.cytomine.appengine.dto.inputs.task.TaskRunParameterValue;
import be.cytomine.appengine.dto.inputs.task.types.bool.BooleanValue;
import be.cytomine.appengine.dto.inputs.task.types.collection.CollectionItemValue;
import be.cytomine.appengine.dto.inputs.task.types.collection.CollectionValue;
import be.cytomine.appengine.dto.inputs.task.types.datetime.DateTimeValue;
import be.cytomine.appengine.dto.inputs.task.types.enumeration.EnumerationValue;
import be.cytomine.appengine.dto.inputs.task.types.integer.IntegerValue;
import be.cytomine.appengine.dto.inputs.task.types.number.NumberValue;
import be.cytomine.appengine.dto.inputs.task.types.string.StringValue;
import be.cytomine.appengine.dto.responses.errors.AppEngineError;
import be.cytomine.appengine.dto.responses.errors.ErrorBuilder;
import be.cytomine.appengine.dto.responses.errors.ErrorCode;
import be.cytomine.appengine.exceptions.ProvisioningException;
import be.cytomine.appengine.handlers.SchedulerHandler;
import be.cytomine.appengine.models.task.Run;
import be.cytomine.appengine.models.task.RunEvent;
import be.cytomine.appengine.models.task.RunEventDetails;
import be.cytomine.appengine.models.task.RunEventParams;
import be.cytomine.appengine.models.task.Task;
import be.cytomine.appengine.models.task.ValueType;
import be.cytomine.appengine.repositories.RunRepository;
import be.cytomine.appengine.services.RunEventService;
import be.cytomine.appengine.services.RunService;
import be.cytomine.appengine.services.TaskProvisioningService;
import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.RunEventLevel;
import be.cytomine.appengine.states.TaskRunState;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TaskRunController.class)
class TaskRunControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private RunRepository runRepository;

    @MockitoBean
    private RunService runService;

    @MockitoBean
    private SchedulerHandler schedulerHandler;

    @MockitoBean
    private TaskProvisioningService taskProvisioningService;

    @MockitoBean
    private RunEventService runEventService;

    @Value("${app-engine.api_prefix}")
    private String apiPrefix;

    @Value("${app-engine.api_version}")
    private String apiVersion;

    private String baseUrl() {
        return apiPrefix + apiVersion + "/task-runs";
    }

    private static TaskRunParameterValue buildOutput(TaskRunParameterValue value, ValueType type) {
        value.setTaskRunId(randomUUID());
        value.setParameterName(randomUUID().toString());
        value.setType(type);
        return value;
    }

    private static Stream<Arguments> primitiveOutputValueProvider() {
        return Stream.of(
            Arguments.of(buildOutput(new BooleanValue(true), ValueType.BOOLEAN)),
            Arguments.of(buildOutput(new IntegerValue(42), ValueType.INTEGER)),
            Arguments.of(buildOutput(new NumberValue(4.2), ValueType.NUMBER)),
            Arguments.of(buildOutput(new StringValue("hello"), ValueType.STRING)),
            Arguments.of(buildOutput(new EnumerationValue("enum"), ValueType.ENUMERATION)),
            Arguments.of(buildOutput(new DateTimeValue(Instant.now()), ValueType.DATETIME))
        );
    }

    @ParameterizedTest
    @MethodSource("primitiveOutputValueProvider")
    void getRunOutputsShouldReturnOkWithPrimitiveOutputs(TaskRunParameterValue output) throws Exception {
        String runId = randomUUID().toString();
        List<TaskRunParameterValue> outputs = List.of(output);
        when(taskProvisioningService.retrieveRunOutputs(runId)).thenReturn(outputs);

        mockMvc.perform(get(baseUrl() + "/" + runId + "/outputs").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(content().json(objectMapper.writeValueAsString(outputs), JsonCompareMode.STRICT));
    }

    @Test
    void getRunOutputsShouldReturnOkWithAllPrimitiveOutputs() throws Exception {
        String runId = randomUUID().toString();
        List<TaskRunParameterValue> outputs = primitiveOutputValueProvider()
            .map(args -> (TaskRunParameterValue) args.get()[0])
            .toList();
        when(taskProvisioningService.retrieveRunOutputs(runId)).thenReturn(outputs);

        mockMvc.perform(get(baseUrl() + "/" + runId + "/outputs").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(content().json(objectMapper.writeValueAsString(outputs), JsonCompareMode.STRICT));
    }

    @Test
    void getRunOutputsShouldReturnOkWithEmptyList() throws Exception {
        String runId = randomUUID().toString();
        when(taskProvisioningService.retrieveRunOutputs("run-empty")).thenReturn(List.of());

        mockMvc.perform(get(baseUrl() + "/" + runId + "/outputs"))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(content().json(objectMapper.writeValueAsString(List.of()), JsonCompareMode.STRICT))
            .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void getRunOutputsShouldReturnOkWithNestedGeometryCollectionOutputs() throws Exception {
        String runId = randomUUID().toString();

        CollectionValue geometryInner = new CollectionValue(
            List.of(
                new CollectionItemValue(
                    0,
                    "{\"type\": \"Polygon\", \"coordinates\": [[[36.295784, 52.0], [35.856007, 50.437344]]]}"
                ),
                new CollectionItemValue(
                    1,
                    "{\"type\": \"Polygon\", \"coordinates\": [[[78.462036, 52.0], [77.688614, 50.470638]]]}"
                ),
                new CollectionItemValue(
                    2,
                    "{\"type\": \"Polygon\", \"coordinates\": [[[93.146004, 40.0], [92.848824, 38.239861]]]}"
                ),
                new CollectionItemValue(
                    3,
                    "{\"type\": \"Polygon\", \"coordinates\": [[[52.529213, 2.0], [52.444271, 0.320328]]]}"
                )
            ),
            ValueType.GEOMETRY
        );

        // Outer geometry CollectionValue (subType=ARRAY)
        CollectionValue geometryOuter = (CollectionValue) buildOutput(new CollectionValue(), ValueType.ARRAY);
        geometryOuter.setValue(List.of(geometryInner));
        geometryOuter.setSubType(ValueType.ARRAY);

        // Inner number CollectionValue (subType=NUMBER)
        CollectionValue numberInner = new CollectionValue(
            List.of(
                new CollectionItemValue(0, 0.8604097f),
                new CollectionItemValue(1, 0.85321754f),
                new CollectionItemValue(2, 0.83373106f),
                new CollectionItemValue(3, 0.56986123f)
            ),
            ValueType.NUMBER
        );

        CollectionValue numberOuter = (CollectionValue) buildOutput(new CollectionValue(), ValueType.ARRAY);
        numberOuter.setValue(List.of(numberInner));
        numberOuter.setSubType(ValueType.ARRAY);

        List<TaskRunParameterValue> outputs = List.of(geometryOuter, numberOuter);
        when(taskProvisioningService.retrieveRunOutputs(runId)).thenReturn(outputs);

        String result = mockMvc.perform(get(baseUrl() + "/" + runId + "/outputs")
                .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(content().json(objectMapper.writeValueAsString(outputs), JsonCompareMode.STRICT))
            .andReturn()
            .getResponse()
            .getContentAsString();

        // outer CollectionValue MUST have parent fields
        assertThat(result).contains("\"parameterName\":\"" + geometryOuter.getParameterName() + "\"");
        assertThat(result).contains("\"taskRunId\":\"" + geometryOuter.getTaskRunId() + "\"");
        assertThat(result).contains("\"parameterName\":\"" + numberOuter.getParameterName() + "\"");
        assertThat(result).contains("\"taskRunId\":\"" + numberOuter.getTaskRunId() + "\"");

        // CollectionItemValue MUST NOT have parent fields (intentionally ignored)
        // CollectionItemValue MUST have index and value
        JsonNode root = objectMapper.readTree(result);
        for (int outerIndex = 0; outerIndex < root.size(); outerIndex++) {
            JsonNode items = root.get(outerIndex).get("value").get(0).get("value");
            for (JsonNode item : items) {
                assertThat(item.has("taskRunId")).isFalse();
                assertThat(item.has("type")).isFalse();
                assertThat(item.has("parameterName")).isFalse();
                assertThat(item.has("index")).isTrue();
                assertThat(item.has("value")).isTrue();
            }
        }
    }

    @Test
    void getRunOutputsShouldReturnNotFoundWhenRunIdNotFound() throws Exception {
        AppEngineError error = ErrorBuilder.build(ErrorCode.RUN_NOT_FOUND);
        ProvisioningException exception = new ProvisioningException(error);
        when(taskProvisioningService.retrieveRunOutputs("unknown-run")).thenThrow(exception);

        mockMvc.perform(get(baseUrl() + "/unknown-run/outputs").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isNotFound())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.errorCode").value("APPE-internal-run-not-found-error"))
            .andExpect(jsonPath("$.message").value(error.getMessage()));
    }

    private Run runInState(TaskRunState state) {
        Task task = new Task();
        task.setName("identity");
        return new Run(randomUUID(), state, task);
    }

    @Test
    void getRunLogsShouldReturnAppOutput() throws Exception {
        Run run = runInState(TaskRunState.FINISHED);
        when(runRepository.findById(run.getId())).thenReturn(Optional.of(run));
        when(schedulerHandler.getRunLogs(run, null)).thenReturn(Optional.of("hello"));

        mockMvc.perform(get(baseUrl() + "/" + run.getId() + "/logs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.available").value(true))
            .andExpect(jsonPath("$.content").value("hello"));
    }

    @Test
    void getRunLogsShouldBeUnavailableWhenPodCannotBeRead() throws Exception {
        Run run = runInState(TaskRunState.FAILED);
        when(runRepository.findById(run.getId())).thenReturn(Optional.of(run));
        when(schedulerHandler.getRunLogs(run, null)).thenReturn(Optional.empty());

        mockMvc.perform(get(baseUrl() + "/" + run.getId() + "/logs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.available").value(false))
            .andExpect(jsonPath("$.content").value(""));
    }

    @Test
    void getRunLogsShouldNotReadPodBeforeTheAppRuns() throws Exception {
        Run run = runInState(TaskRunState.QUEUED);
        when(runRepository.findById(run.getId())).thenReturn(Optional.of(run));

        mockMvc.perform(get(baseUrl() + "/" + run.getId() + "/logs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.available").value(false));
        verify(schedulerHandler, never()).getRunLogs(any(), any());
    }

    @Test
    void getRunLogsShouldLimitTailLines() throws Exception {
        Run run = runInState(TaskRunState.RUNNING);
        when(runRepository.findById(run.getId())).thenReturn(Optional.of(run));
        when(schedulerHandler.getRunLogs(eq(run), eq(10000))).thenReturn(Optional.of(""));

        mockMvc.perform(get(baseUrl() + "/" + run.getId() + "/logs").param("tail", "999999"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.available").value(true));
    }

    @Test
    void getRunEventsShouldReturnEventsInOrder() throws Exception {
        UUID runId = randomUUID();
        RunEvent created = new RunEvent(
            randomUUID(), runId, LocalDateTime.now().minusMinutes(1),
            RunEventLevel.INFO, RunEventCode.RUN_CREATED, RunEventParams.none()
        );
        RunEvent failed = new RunEvent(
            randomUUID(), runId, LocalDateTime.now(),
            RunEventLevel.ERROR, RunEventCode.TASK_FAILED, RunEventParams.builder().exitCode(3).build()
        );
        when(runRepository.existsById(runId)).thenReturn(true);
        when(runEventService.getEvents(runId)).thenReturn(List.of(created, failed));

        mockMvc.perform(get(baseUrl() + "/" + runId + "/events"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].code").value("RUN_CREATED"))
            .andExpect(jsonPath("$[1].code").value("TASK_FAILED"))
            .andExpect(jsonPath("$[1].level").value("ERROR"))
            .andExpect(jsonPath("$[1].params.exitCode").value(3));
    }

    @Test
    void getRunEventsShouldOnlyIncludeDetailsWhenAsked() throws Exception {
        UUID runId = randomUUID();
        RunEvent failed = new RunEvent(
            randomUUID(), runId, LocalDateTime.now(),
            RunEventLevel.ERROR, RunEventCode.IMAGE_PULL_FAILED, RunEventParams.none(),
            RunEventDetails.builder().reason("ImagePullBackOff").build()
        );
        when(runRepository.existsById(runId)).thenReturn(true);
        when(runEventService.getEvents(runId)).thenReturn(List.of(failed));

        mockMvc.perform(get(baseUrl() + "/" + runId + "/events"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].details").doesNotExist());

        mockMvc.perform(get(baseUrl() + "/" + runId + "/events").param("includeDetails", "true"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].details.reason").value("ImagePullBackOff"));
    }

    @Test
    void getRunEventsShouldReturnNotFoundForUnknownRun() throws Exception {
        UUID runId = randomUUID();
        when(runRepository.existsById(runId)).thenReturn(false);

        mockMvc.perform(get(baseUrl() + "/" + runId + "/events"))
            .andExpect(status().isNotFound());
    }

    @Test
    void serverErrorsShouldNotExposeInternalDetails() throws Exception {
        String runId = randomUUID().toString();
        when(taskProvisioningService.retrieveRunOutputs(runId))
            .thenThrow(new IllegalStateException("pod task-123 in namespace app-engine-tasks unreachable"));

        mockMvc.perform(get(baseUrl() + "/" + runId + "/outputs"))
            .andExpect(status().isInternalServerError())
            .andExpect(content().string(not(containsString("app-engine-tasks"))))
            .andExpect(content().string(not(containsString("task-123"))));
    }

    static Stream<Arguments> stateActionBodies() {
        return Stream.of(
            Arguments.of("{\"desired\": \"FAILED\", \"reason\": \"LAUNCH_FAILED\"}", Optional.of("LAUNCH_FAILED")),
            Arguments.of("{\"desired\": \"FAILED\", \"reason\": null}", Optional.empty()),
            Arguments.of("{\"desired\": \"FAILED\"}", Optional.empty())
        );
    }

    @ParameterizedTest
    @MethodSource("stateActionBodies")
    void updateStateShouldReadOptionalReason(String body, Optional<String> expectedReason) throws Exception {
        String runId = randomUUID().toString();

        mockMvc.perform(post(baseUrl() + "/" + runId + "/state-actions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk());

        ArgumentCaptor<State> captor = ArgumentCaptor.forClass(State.class);
        verify(taskProvisioningService).updateRunState(eq(runId), captor.capture());
        assertThat(captor.getValue().desired()).isEqualTo(TaskRunState.FAILED);
        assertThat(captor.getValue().reason()).isEqualTo(expectedReason);
    }
}
