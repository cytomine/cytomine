package be.cytomine.appengine.handlers.scheduler.impl.utils;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import io.fabric8.kubernetes.api.model.ContainerStatus;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodStatus;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.informers.ResourceEventHandler;
import jakarta.persistence.OptimisticLockException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;

import be.cytomine.appengine.models.task.Run;
import be.cytomine.appengine.repositories.RunRepository;
import be.cytomine.appengine.states.TaskRunState;

@Slf4j
@RequiredArgsConstructor
public class PodInformer implements ResourceEventHandler<Pod> {

    private static final int MAX_ATTEMPTS = 3;

    private static final Map<TaskRunState, Integer> SCHEDULER_STATES_ORDER = Map.of(
        TaskRunState.QUEUING, 0,
        TaskRunState.QUEUED, 1,
        TaskRunState.PENDING, 2,
        TaskRunState.RUNNING, 3
    );

    private static final Set<String> FATAL_WAITING_REASONS = Set.of(
        "ImagePullBackOff",
        "InvalidImageName",
        "ErrImageNeverPull",
        "CreateContainerConfigError",
        "CreateContainerError"
    );

    private final RunRepository runRepository;

    private final KubernetesClient kubernetesClient;

    @Override
    public void onAdd(Pod pod) {
        handle(pod);
    }

    @Override
    public void onUpdate(Pod oldPod, Pod newPod) {
        handle(newPod);
    }

    @Override
    public void onDelete(Pod pod, boolean deletedFinalStateUnknown) {
        log.info("Pod Informer: pod {} deleted", pod.getMetadata().getName());
        updateRun(pod, TaskRunState.FAILED);
    }

    private void handle(Pod pod) {
        Optional<String> fatalReason = findFatalWaitingReason(pod);
        if (fatalReason.isPresent()) {
            log.warn("Pod Informer: pod {} cannot start ({})", pod.getMetadata().getName(), fatalReason.get());
            if (updateRun(pod, TaskRunState.FAILED)) {
                deletePod(pod);
            }
            return;
        }

        TaskRunState target = resolveState(pod);
        if (target != null) {
            updateRun(pod, target);
        }
    }

    private TaskRunState resolveState(Pod pod) {
        PodStatus status = pod.getStatus();
        String phase = status == null ? null : status.getPhase();
        if (phase == null) {
            return TaskRunState.QUEUED;
        }

        return switch (phase) {
            case "Pending" -> isScheduled(status) ? TaskRunState.PENDING : TaskRunState.QUEUED;
            case "Running" -> TaskRunState.RUNNING;
            case "Succeeded", "Failed", "Unknown" -> TaskRunState.FAILED;
            default -> null;
        };
    }

    private boolean isScheduled(PodStatus status) {
        if (status.getConditions() == null) {
            return false;
        }

        return status.getConditions().stream()
            .anyMatch(condition -> "PodScheduled".equals(condition.getType())
                && "True".equals(condition.getStatus()));
    }

    private Optional<String> findFatalWaitingReason(Pod pod) {
        PodStatus status = pod.getStatus();
        if (status == null) {
            return Optional.empty();
        }

        return Stream.of(status.getInitContainerStatuses(), status.getContainerStatuses())
            .filter(Objects::nonNull)
            .flatMap(List::stream)
            .map(ContainerStatus::getState)
            .filter(state -> state != null && state.getWaiting() != null)
            .map(state -> state.getWaiting().getReason())
            .filter(FATAL_WAITING_REASONS::contains)
            .findFirst();
    }

    private boolean updateRun(Pod pod, TaskRunState target) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return tryUpdateRun(pod, target);
            } catch (OptimisticLockingFailureException | OptimisticLockException e) {
                if (attempt == MAX_ATTEMPTS) {
                    log.error("Pod Informer: failed to update run of pod {}", pod.getMetadata().getName(), e);
                    return false;
                }
                sleepBeforeRetry();
            }
        }

        return false;
    }

    private boolean tryUpdateRun(Pod pod, TaskRunState target) {
        Run run = getRun(pod);
        if (run == null) {
            return false;
        }

        Integer currentOrder = SCHEDULER_STATES_ORDER.get(run.getState());
        if (currentOrder == null) {
            return false;
        }

        Integer targetOrder = SCHEDULER_STATES_ORDER.get(target);
        if (targetOrder != null && targetOrder <= currentOrder) {
            return false;
        }

        run.setState(target);
        runRepository.saveAndFlush(run);
        log.info("Pod Informer: set Run {} to {}", run.getId(), target);
        return true;
    }

    private Run getRun(Pod pod) {
        Map<String, String> labels = pod.getMetadata().getLabels();
        String runId = labels == null ? null : labels.get("runId");
        if (runId == null) {
            return null;
        }

        UUID id;
        try {
            id = UUID.fromString(runId);
        } catch (IllegalArgumentException e) {
            log.warn("Pod Informer: invalid run id {} on pod {}", runId, pod.getMetadata().getName());
            return null;
        }

        Optional<Run> run = runRepository.findById(id);
        if (run.isEmpty()) {
            log.warn("Pod Informer: run {} not found", runId);
            return null;
        }

        return run.get();
    }

    private void deletePod(Pod pod) {
        try {
            kubernetesClient.pods()
                .inNamespace(pod.getMetadata().getNamespace())
                .withName(pod.getMetadata().getName())
                .delete();
        } catch (KubernetesClientException e) {
            log.error("Pod Informer: failed to delete pod {}", pod.getMetadata().getName(), e);
        }
    }

    private void sleepBeforeRetry() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Retry interrupted", e);
        }
    }
}
