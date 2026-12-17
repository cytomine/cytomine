package be.cytomine.appengine.unit.handlers;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import io.fabric8.kubernetes.api.model.ContainerStatus;
import io.fabric8.kubernetes.api.model.ContainerStatusBuilder;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodBuilder;
import io.fabric8.kubernetes.api.model.PodConditionBuilder;
import io.fabric8.kubernetes.api.model.PodList;
import io.fabric8.kubernetes.api.model.PodStatus;
import io.fabric8.kubernetes.api.model.PodStatusBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.PodResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import be.cytomine.appengine.handlers.scheduler.impl.utils.PodInformer;
import be.cytomine.appengine.models.task.Run;
import be.cytomine.appengine.models.task.RunEvent;
import be.cytomine.appengine.models.task.RunEventDetails;
import be.cytomine.appengine.models.task.RunEventParams;
import be.cytomine.appengine.models.task.Task;
import be.cytomine.appengine.repositories.RunRepository;
import be.cytomine.appengine.services.RunEventService;
import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.RunEventLevel;
import be.cytomine.appengine.states.TaskRunState;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class PodInformerTest {

    private static final String NAMESPACE = "tasks";

    @Mock
    private RunRepository runRepository;

    @Mock
    private RunEventService runEventService;

    @Mock
    private KubernetesClient kubernetesClient;

    @Mock
    private MixedOperation<Pod, PodList, PodResource> podOperation;

    @Mock
    private NonNamespaceOperation<Pod, PodList, PodResource> namespacedPodOperation;

    @Mock
    private PodResource podResource;

    private PodInformer podInformer;

    private Run run;

    @BeforeEach
    public void setUp() {
        podInformer = new PodInformer(runRepository, kubernetesClient, runEventService);
        Task task = new Task();
        task.setCpus(2);
        task.setRam("4Gi");
        task.setGpus(0);
        run = new Run(UUID.randomUUID(), TaskRunState.QUEUING, task);
    }

    private Pod pod(PodStatus status) {
        return new PodBuilder()
            .withNewMetadata()
            .withName("task-" + run.getId())
            .withNamespace(NAMESPACE)
            .withLabels(Map.of("runId", run.getId().toString()))
            .endMetadata()
            .withStatus(status)
            .build();
    }

    private PodStatus phase(String phase) {
        return new PodStatusBuilder().withPhase(phase).build();
    }

    private ContainerStatus terminatedTask(int exitCode, String reason) {
        return new ContainerStatusBuilder()
            .withName("task")
            .withNewState().withNewTerminated().withExitCode(exitCode).withReason(reason).endTerminated().endState()
            .build();
    }

    private PodStatus runningTask() {
        return new PodStatusBuilder()
            .withPhase("Running")
            .withContainerStatuses(List.of(new ContainerStatusBuilder()
                .withName("task")
                .withNewState().withNewRunning().endRunning().endState()
                .build()))
            .build();
    }

    private void givenRunInState(TaskRunState state) {
        run.setState(state);
        when(runRepository.findById(run.getId())).thenReturn(Optional.of(run));
    }

    @DisplayName("Set QUEUED and record it when the pod is accepted but not yet scheduled")
    @Test
    public void onAddShouldSetQueued() {
        givenRunInState(TaskRunState.QUEUING);

        podInformer.onAdd(pod(phase("Pending")));

        assertEquals(TaskRunState.QUEUED, run.getState());
        assertNotNull(run.getLastStateTransitionAt());
        verify(runRepository).saveAndFlush(run);
        verifyRecorded(RunEventCode.QUEUED);
    }

    @DisplayName("Record the requested resources when no node can take the pod")
    @Test
    public void onUpdateShouldRecordWaitingForResources() {
        givenRunInState(TaskRunState.QUEUED);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Pending")
            .withConditions(new PodConditionBuilder()
                .withType("PodScheduled").withStatus("False").withReason("Unschedulable")
                .withMessage("0/1 nodes are available").build())
            .build();

        podInformer.onUpdate(pod(phase("Pending")), pod(status));

        verify(runEventService).record(
            eq(run.getId()),
            eq(RunEventCode.WAITING_FOR_RESOURCES),
            eq(RunEventParams.builder().cpus(2).ram("4Gi").gpus(0).build()),
            eq(RunEventDetails.builder()
                .pod("task-" + run.getId())
                .schedulerMessage("0/1 nodes are available")
                .build())
        );
    }

    @DisplayName("Set PENDING and record it when the pod is scheduled on a node")
    @Test
    public void onUpdateShouldSetPendingWhenScheduled() {
        givenRunInState(TaskRunState.QUEUED);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Pending")
            .withConditions(new PodConditionBuilder().withType("PodScheduled").withStatus("True").build())
            .build();

        podInformer.onUpdate(pod(phase("Pending")), pod(status));

        assertEquals(TaskRunState.PENDING, run.getState());
        verifyRecorded(RunEventCode.SCHEDULED);
    }

    @DisplayName("Set RUNNING and record the start when the app container runs")
    @Test
    public void onUpdateShouldSetRunning() {
        givenRunInState(TaskRunState.PENDING);

        podInformer.onUpdate(pod(phase("Pending")), pod(runningTask()));

        assertEquals(TaskRunState.RUNNING, run.getState());
        verifyRecorded(RunEventCode.STARTED);
    }

    @DisplayName("Never move a run backwards")
    @Test
    public void onUpdateShouldNotMoveBackwards() {
        givenRunInState(TaskRunState.RUNNING);

        podInformer.onUpdate(pod(phase("Running")), pod(phase("Pending")));

        assertEquals(TaskRunState.RUNNING, run.getState());
        verify(runRepository, never()).saveAndFlush(any());
    }

    @DisplayName("Never change or record anything for a run in a final state")
    @Test
    public void onUpdateShouldIgnoreFinalRuns() {
        givenRunInState(TaskRunState.FINISHED);

        podInformer.onUpdate(pod(phase("Running")), pod(phase("Succeeded")));

        assertEquals(TaskRunState.FINISHED, run.getState());
        verify(runRepository, never()).saveAndFlush(any());
        verify(runEventService, never()).record(any(), any());
        verify(runEventService, never()).record(any(), any(), any(RunEventParams.class));
        verify(runEventService, never())
            .record(any(), any(), any(RunEventParams.class), any(RunEventDetails.class));
    }

    @DisplayName("Record the exit code when the task container ends successfully")
    @Test
    public void onUpdateShouldRecordTaskExit() {
        givenRunInState(TaskRunState.RUNNING);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Running")
            .withContainerStatuses(List.of(terminatedTask(0, "Completed")))
            .build();

        podInformer.onUpdate(pod(phase("Running")), pod(status));

        verify(runEventService).record(
            eq(run.getId()),
            eq(RunEventCode.TASK_EXITED),
            eq(RunEventParams.builder().exitCode(0).build()),
            any(RunEventDetails.class)
        );
    }

    @DisplayName("Record that the app started before it finished when it ended before being seen running")
    @Test
    public void onUpdateShouldRecordStartBeforeExitForFastTasks() {
        givenRunInState(TaskRunState.PENDING);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Running")
            .withContainerStatuses(List.of(terminatedTask(0, "Completed")))
            .build();

        podInformer.onUpdate(pod(phase("Pending")), pod(status));

        InOrder order = inOrder(runEventService);
        order.verify(runEventService).record(
            eq(run.getId()),
            eq(RunEventCode.STARTED),
            eq(RunEventParams.none()),
            any(RunEventDetails.class)
        );
        order.verify(runEventService).record(
            eq(run.getId()),
            eq(RunEventCode.TASK_EXITED),
            eq(RunEventParams.builder().exitCode(0).build()),
            any(RunEventDetails.class)
        );
    }

    @DisplayName("Record that the app could not start instead of a start and a failure")
    @Test
    public void onUpdateShouldRecordStartFailure() {
        givenRunInState(TaskRunState.PENDING);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Running")
            .withContainerStatuses(List.of(terminatedTask(128, "StartError")))
            .build();

        podInformer.onUpdate(pod(phase("Pending")), pod(status));

        assertEquals(TaskRunState.RUNNING, run.getState());
        verify(runEventService).record(
            eq(run.getId()),
            eq(RunEventCode.CONTAINER_START_FAILED),
            eq(RunEventParams.none()),
            any(RunEventDetails.class)
        );
        verifyNotRecorded(RunEventCode.STARTED);
        verifyNotRecorded(RunEventCode.TASK_FAILED);
    }

    @DisplayName("Do not record a start when only the helper containers run")
    @Test
    public void onUpdateShouldNotRecordStartWithoutAppContainer() {
        givenRunInState(TaskRunState.PENDING);

        podInformer.onUpdate(pod(phase("Pending")), pod(phase("Running")));

        assertEquals(TaskRunState.RUNNING, run.getState());
        verifyNotRecorded(RunEventCode.STARTED);
    }

    @DisplayName("Record a task failure with its exit code")
    @Test
    public void onUpdateShouldRecordTaskFailure() {
        givenRunInState(TaskRunState.RUNNING);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Running")
            .withContainerStatuses(List.of(terminatedTask(3, "Error")))
            .build();

        podInformer.onUpdate(pod(phase("Running")), pod(status));

        verify(runEventService).record(
            eq(run.getId()),
            eq(RunEventCode.TASK_FAILED),
            eq(RunEventParams.builder().exitCode(3).build()),
            any(RunEventDetails.class)
        );
    }

    @DisplayName("Record out of memory with the task memory limit")
    @Test
    public void onUpdateShouldRecordOutOfMemory() {
        givenRunInState(TaskRunState.RUNNING);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Running")
            .withContainerStatuses(List.of(terminatedTask(137, "OOMKilled")))
            .build();

        podInformer.onUpdate(pod(phase("Running")), pod(status));

        verify(runEventService).record(
            eq(run.getId()),
            eq(RunEventCode.OUT_OF_MEMORY),
            eq(RunEventParams.builder().ram("4Gi").build()),
            any(RunEventDetails.class)
        );
    }

    @DisplayName("Record an input transfer failure when an init container fails")
    @Test
    public void onUpdateShouldRecordInputTransferFailure() {
        givenRunInState(TaskRunState.PENDING);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Failed")
            .withInitContainerStatuses(List.of(new ContainerStatusBuilder()
                .withName("inputs-provisioning")
                .withNewState().withNewTerminated().withExitCode(6).endTerminated().endState()
                .build()))
            .build();
        RunEvent recorded = new RunEvent(
            UUID.randomUUID(),
            run.getId(),
            LocalDateTime.now(),
            RunEventLevel.ERROR,
            RunEventCode.INPUT_TRANSFER_FAILED,
            RunEventParams.none()
        );
        when(runEventService.getEvents(run.getId())).thenReturn(List.of(recorded));

        podInformer.onUpdate(pod(phase("Pending")), pod(status));

        assertEquals(TaskRunState.FAILED, run.getState());
        verifyRecorded(RunEventCode.INPUT_TRANSFER_FAILED);
        verifyNotRecorded(RunEventCode.RUN_STOPPED);
    }

    @DisplayName("Record a generic stop when the pod failed without a known reason")
    @Test
    public void onUpdateShouldRecordRunStoppedWhenPodFailedWithoutReason() {
        givenRunInState(TaskRunState.RUNNING);
        when(runEventService.getEvents(run.getId())).thenReturn(List.of());

        podInformer.onUpdate(pod(phase("Running")), pod(phase("Failed")));

        assertEquals(TaskRunState.FAILED, run.getState());
        verifyRecorded(RunEventCode.RUN_STOPPED);
    }

    @DisplayName("Record missing outputs when the pod succeeded without the outputs being received")
    @Test
    public void onUpdateShouldSetFailedWhenPodSucceededWithoutOutputs() {
        givenRunInState(TaskRunState.RUNNING);

        podInformer.onUpdate(pod(phase("Running")), pod(phase("Succeeded")));

        assertEquals(TaskRunState.FAILED, run.getState());
        verifyRecorded(RunEventCode.OUTPUTS_NOT_RECEIVED);
    }

    @DisplayName("Fail, record and delete the pod when the task image cannot be pulled")
    @Test
    public void onUpdateShouldFailAndDeletePodOnImagePullBackOff() {
        givenRunInState(TaskRunState.PENDING);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Pending")
            .withContainerStatuses(List.of(new ContainerStatusBuilder()
                .withName("task")
                .withNewState().withNewWaiting().withReason("ImagePullBackOff").endWaiting().endState()
                .build()))
            .build();
        when(kubernetesClient.pods()).thenReturn(podOperation);
        when(podOperation.inNamespace(NAMESPACE)).thenReturn(namespacedPodOperation);
        when(namespacedPodOperation.withName("task-" + run.getId())).thenReturn(podResource);

        podInformer.onUpdate(pod(phase("Pending")), pod(status));

        assertEquals(TaskRunState.FAILED, run.getState());
        verifyRecorded(RunEventCode.IMAGE_PULL_FAILED);
        verify(podResource).delete();
    }

    @DisplayName("Fail and record when the pod is deleted before the run ends")
    @Test
    public void onDeleteShouldSetFailed() {
        givenRunInState(TaskRunState.RUNNING);

        podInformer.onDelete(pod(phase("Running")), false);

        assertEquals(TaskRunState.FAILED, run.getState());
        verifyRecorded(RunEventCode.RUN_STOPPED);
    }

    @DisplayName("Retry when the run was updated concurrently")
    @Test
    public void onUpdateShouldRetryOnOptimisticLockingFailure() {
        Run current = new Run(run.getId(), TaskRunState.QUEUED, null);
        Run stale = new Run(run.getId(), TaskRunState.QUEUED, null);
        Run fresh = new Run(run.getId(), TaskRunState.PENDING, null);
        when(runRepository.findById(run.getId()))
            .thenReturn(Optional.of(current), Optional.of(stale), Optional.of(fresh));
        when(runRepository.saveAndFlush(stale))
            .thenThrow(new ObjectOptimisticLockingFailureException(Run.class, run.getId()));

        podInformer.onUpdate(pod(phase("Pending")), pod(runningTask()));

        verify(runRepository).saveAndFlush(fresh);
        assertEquals(TaskRunState.RUNNING, fresh.getState());
        verifyRecorded(RunEventCode.STARTED);
    }

    @DisplayName("Ignore pods without a run id label")
    @Test
    public void onAddShouldIgnorePodsWithoutRunId() {
        Pod pod = new PodBuilder()
            .withNewMetadata().withName("other").withNamespace(NAMESPACE).endMetadata()
            .withStatus(phase("Running"))
            .build();

        podInformer.onAdd(pod);

        verify(runRepository, never()).findById(any());
    }

    private void verifyRecorded(RunEventCode code) {
        verify(runEventService)
            .record(eq(run.getId()), eq(code), eq(RunEventParams.none()), any(RunEventDetails.class));
    }

    private void verifyNotRecorded(RunEventCode code) {
        verify(runEventService, never())
            .record(eq(run.getId()), eq(code), any(RunEventParams.class), any(RunEventDetails.class));
    }
}
