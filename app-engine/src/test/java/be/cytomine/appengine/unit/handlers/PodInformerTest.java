package be.cytomine.appengine.unit.handlers;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import be.cytomine.appengine.handlers.scheduler.impl.utils.PodInformer;
import be.cytomine.appengine.models.task.Run;
import be.cytomine.appengine.repositories.RunRepository;
import be.cytomine.appengine.states.TaskRunState;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class PodInformerTest {

    private static final String NAMESPACE = "tasks";

    @Mock
    private RunRepository runRepository;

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
        podInformer = new PodInformer(runRepository, kubernetesClient);
        run = new Run(UUID.randomUUID(), TaskRunState.QUEUING, null);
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

    private void givenRunInState(TaskRunState state) {
        run.setState(state);
        when(runRepository.findById(run.getId())).thenReturn(Optional.of(run));
    }

    @DisplayName("Set QUEUED when the pod is accepted but not yet scheduled on a node")
    @Test
    public void onAddShouldSetQueued() {
        givenRunInState(TaskRunState.QUEUING);

        podInformer.onAdd(pod(phase("Pending")));

        assertEquals(TaskRunState.QUEUED, run.getState());
        assertNotNull(run.getLastStateTransitionAt());
        verify(runRepository).saveAndFlush(run);
    }

    @DisplayName("Set PENDING when the pod is scheduled on a node")
    @Test
    public void onUpdateShouldSetPendingWhenScheduled() {
        givenRunInState(TaskRunState.QUEUED);
        PodStatus status = new PodStatusBuilder()
            .withPhase("Pending")
            .withConditions(new PodConditionBuilder().withType("PodScheduled").withStatus("True").build())
            .build();

        podInformer.onUpdate(pod(phase("Pending")), pod(status));

        assertEquals(TaskRunState.PENDING, run.getState());
    }

    @DisplayName("Set RUNNING when the pod is running")
    @Test
    public void onUpdateShouldSetRunning() {
        givenRunInState(TaskRunState.PENDING);

        podInformer.onUpdate(pod(phase("Pending")), pod(phase("Running")));

        assertEquals(TaskRunState.RUNNING, run.getState());
    }

    @DisplayName("Never move a run backwards")
    @Test
    public void onUpdateShouldNotMoveBackwards() {
        givenRunInState(TaskRunState.RUNNING);

        podInformer.onUpdate(pod(phase("Running")), pod(phase("Pending")));

        assertEquals(TaskRunState.RUNNING, run.getState());
        verify(runRepository, never()).saveAndFlush(any());
    }

    @DisplayName("Never change a run in a final state")
    @Test
    public void onUpdateShouldIgnoreFinalRuns() {
        givenRunInState(TaskRunState.FINISHED);

        podInformer.onUpdate(pod(phase("Running")), pod(phase("Succeeded")));

        assertEquals(TaskRunState.FINISHED, run.getState());
        verify(runRepository, never()).saveAndFlush(any());
    }

    @DisplayName("Set FAILED when the pod failed")
    @Test
    public void onUpdateShouldSetFailedWhenPodFailed() {
        givenRunInState(TaskRunState.RUNNING);

        podInformer.onUpdate(pod(phase("Running")), pod(phase("Failed")));

        assertEquals(TaskRunState.FAILED, run.getState());
    }

    @DisplayName("Set FAILED when the pod succeeded without the outputs being received")
    @Test
    public void onUpdateShouldSetFailedWhenPodSucceededWithoutOutputs() {
        givenRunInState(TaskRunState.RUNNING);

        podInformer.onUpdate(pod(phase("Running")), pod(phase("Succeeded")));

        assertEquals(TaskRunState.FAILED, run.getState());
    }

    @DisplayName("Set FAILED and delete the pod when the task image cannot be pulled")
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
        verify(podResource).delete();
    }

    @DisplayName("Set FAILED when the pod is deleted before the run ends")
    @Test
    public void onDeleteShouldSetFailed() {
        givenRunInState(TaskRunState.RUNNING);

        podInformer.onDelete(pod(phase("Running")), false);

        assertEquals(TaskRunState.FAILED, run.getState());
    }

    @DisplayName("Retry when the run was updated concurrently")
    @Test
    public void onUpdateShouldRetryOnOptimisticLockingFailure() {
        Run stale = new Run(run.getId(), TaskRunState.QUEUED, null);
        Run fresh = new Run(run.getId(), TaskRunState.PENDING, null);
        when(runRepository.findById(run.getId())).thenReturn(Optional.of(stale), Optional.of(fresh));
        when(runRepository.saveAndFlush(stale))
            .thenThrow(new ObjectOptimisticLockingFailureException(Run.class, run.getId()));

        podInformer.onUpdate(pod(phase("Pending")), pod(phase("Running")));

        verify(runRepository, times(2)).findById(run.getId());
        verify(runRepository).saveAndFlush(fresh);
        assertEquals(TaskRunState.RUNNING, fresh.getState());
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
}
