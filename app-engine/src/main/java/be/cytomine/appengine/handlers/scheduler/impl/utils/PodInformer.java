package be.cytomine.appengine.handlers.scheduler.impl.utils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import io.fabric8.kubernetes.api.model.ContainerStateTerminated;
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
import be.cytomine.appengine.models.task.Task;
import be.cytomine.appengine.repositories.RunRepository;
import be.cytomine.appengine.services.RunEventService;
import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.RunEventLevel;
import be.cytomine.appengine.states.TaskRunState;

@Slf4j
@RequiredArgsConstructor
public class PodInformer implements ResourceEventHandler<Pod> {

    private static final int MAX_ATTEMPTS = 3;

    private static final String TASK_CONTAINER = "task";

    private static final Map<TaskRunState, Integer> SCHEDULER_STATES_ORDER = Map.of(
        TaskRunState.QUEUING, 0,
        TaskRunState.QUEUED, 1,
        TaskRunState.PENDING, 2,
        TaskRunState.RUNNING, 3
    );

    private static final Set<TaskRunState> FINAL_STATES = Set.of(TaskRunState.FINISHED, TaskRunState.FAILED);

    private static final Set<String> IMAGE_PULL_REASONS = Set.of(
        "ImagePullBackOff",
        "InvalidImageName",
        "ErrImageNeverPull"
    );

    private static final Set<String> CONTAINER_START_REASONS = Set.of(
        "CreateContainerConfigError",
        "CreateContainerError"
    );

    private final RunRepository runRepository;

    private final KubernetesClient kubernetesClient;

    private final RunEventService runEventService;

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
        if (updateRun(pod, TaskRunState.FAILED)) {
            UUID runId = getRunId(pod);
            runEventService.record(runId, RunEventCode.RUN_STOPPED);
        }
    }

    private void handle(Pod pod) {
        Run run = getRun(pod);
        if (run == null || FINAL_STATES.contains(run.getState())) {
            return;
        }

        PodStatus status = pod.getStatus();
        Optional<String> fatalReason = findFatalWaitingReason(status);
        if (fatalReason.isPresent()) {
            log.warn("Pod Informer: pod {} cannot start ({})", pod.getMetadata().getName(), fatalReason.get());
            RunEventCode code = IMAGE_PULL_REASONS.contains(fatalReason.get())
                ? RunEventCode.IMAGE_PULL_FAILED
                : RunEventCode.CONTAINER_START_FAILED;
            if (updateRun(pod, TaskRunState.FAILED)) {
                runEventService.record(run.getId(), code);
                deletePod(pod);
            }
            return;
        }

        recordContainerEvents(run, status);

        TaskRunState target = resolveState(status);
        if (target == null || !updateRun(pod, target)) {
            return;
        }

        switch (target) {
            case QUEUED -> runEventService.record(run.getId(), RunEventCode.QUEUED);
            case PENDING -> runEventService.record(run.getId(), RunEventCode.SCHEDULED);
            case RUNNING -> runEventService.record(run.getId(), RunEventCode.STARTED);
            case FAILED -> recordFailure(run, status);
            default -> {
            }
        }
    }

    private void recordContainerEvents(Run run, PodStatus status) {
        if (status == null) {
            return;
        }

        if (isUnschedulable(status)) {
            log.warn("Pod Informer: run {} cannot be scheduled yet: {}", run.getId(), schedulingMessage(status));
            runEventService.record(run.getId(), RunEventCode.WAITING_FOR_RESOURCES, requestedResources(run));
        }

        Optional<ContainerStatus> failedInit = Optional.ofNullable(status.getInitContainerStatuses())
            .orElse(List.of())
            .stream()
            .filter(containerStatus -> {
                ContainerStateTerminated terminated = terminated(containerStatus);
                return terminated != null && !Objects.equals(terminated.getExitCode(), 0);
            })
            .findFirst();
        if (failedInit.isPresent()) {
            ContainerStateTerminated terminated = terminated(failedInit.get());
            log.warn(
                "Pod Informer: run {} init container '{}' exited with code {} ({}: {})",
                run.getId(),
                failedInit.get().getName(),
                terminated.getExitCode(),
                terminated.getReason(),
                terminated.getMessage()
            );
            runEventService.record(run.getId(), RunEventCode.INPUT_TRANSFER_FAILED);
        }

        Optional.ofNullable(status.getContainerStatuses()).orElse(List.of())
            .stream()
            .filter(containerStatus -> TASK_CONTAINER.equals(containerStatus.getName()))
            .map(this::terminated)
            .filter(Objects::nonNull)
            .findFirst()
            .ifPresent(terminated -> recordTaskTermination(run, terminated));
    }

    private void recordTaskTermination(Run run, ContainerStateTerminated terminated) {
        log.info(
            "Pod Informer: run {} task container terminated with code {} ({}: {})",
            run.getId(),
            terminated.getExitCode(),
            terminated.getReason(),
            terminated.getMessage()
        );
        if ("OOMKilled".equals(terminated.getReason())) {
            Map<String, Object> params = new HashMap<>();
            params.put("ram", run.getTask() == null ? "" : String.valueOf(run.getTask().getRam()));
            runEventService.record(run.getId(), RunEventCode.OUT_OF_MEMORY, params);
            return;
        }

        Integer exitCode = terminated.getExitCode();
        Map<String, Object> params = Map.of("exitCode", exitCode == null ? -1 : exitCode);
        RunEventCode code = Objects.equals(exitCode, 0) ? RunEventCode.TASK_EXITED : RunEventCode.TASK_FAILED;
        runEventService.record(run.getId(), code, params);
    }

    private void recordFailure(Run run, PodStatus status) {
        String phase = status == null ? null : status.getPhase();
        if ("Succeeded".equals(phase)) {
            runEventService.record(run.getId(), RunEventCode.OUTPUTS_NOT_RECEIVED);
            return;
        }

        boolean explained = runEventService.getEvents(run.getId())
            .stream()
            .anyMatch(event -> event.getLevel() == RunEventLevel.ERROR);
        if (!explained) {
            runEventService.record(run.getId(), RunEventCode.RUN_STOPPED);
        }
    }

    private Map<String, Object> requestedResources(Run run) {
        Map<String, Object> params = new HashMap<>();
        Task task = run.getTask();
        if (task != null) {
            params.put("cpus", task.getCpus());
            params.put("ram", String.valueOf(task.getRam()));
            params.put("gpus", task.getGpus());
        }
        return params;
    }

    private ContainerStateTerminated terminated(ContainerStatus containerStatus) {
        if (containerStatus.getState() == null) {
            return null;
        }
        return containerStatus.getState().getTerminated();
    }

    private TaskRunState resolveState(PodStatus status) {
        String phase = status == null ? null : status.getPhase();
        if (phase == null) {
            return TaskRunState.QUEUED;
        }

        return switch (phase) {
            case "Pending" -> hasScheduledCondition(status, "True") ? TaskRunState.PENDING : TaskRunState.QUEUED;
            case "Running" -> TaskRunState.RUNNING;
            case "Succeeded", "Failed", "Unknown" -> TaskRunState.FAILED;
            default -> null;
        };
    }

    private boolean isUnschedulable(PodStatus status) {
        if (status.getConditions() == null) {
            return false;
        }

        return status.getConditions().stream()
            .anyMatch(condition -> "PodScheduled".equals(condition.getType())
                && "False".equals(condition.getStatus())
                && "Unschedulable".equals(condition.getReason()));
    }

    private String schedulingMessage(PodStatus status) {
        return status.getConditions().stream()
            .filter(condition -> "PodScheduled".equals(condition.getType()))
            .map(condition -> condition.getMessage() == null ? "" : condition.getMessage())
            .findFirst()
            .orElse("");
    }

    private boolean hasScheduledCondition(PodStatus status, String value) {
        if (status.getConditions() == null) {
            return false;
        }

        return status.getConditions().stream()
            .anyMatch(condition -> "PodScheduled".equals(condition.getType())
                && value.equals(condition.getStatus()));
    }

    private Optional<String> findFatalWaitingReason(PodStatus status) {
        if (status == null) {
            return Optional.empty();
        }

        return Stream.of(status.getInitContainerStatuses(), status.getContainerStatuses())
            .filter(Objects::nonNull)
            .flatMap(List::stream)
            .map(ContainerStatus::getState)
            .filter(state -> state != null && state.getWaiting() != null)
            .map(state -> state.getWaiting().getReason())
            .filter(reason -> IMAGE_PULL_REASONS.contains(reason) || CONTAINER_START_REASONS.contains(reason))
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

    private UUID getRunId(Pod pod) {
        Map<String, String> labels = pod.getMetadata().getLabels();
        String runId = labels == null ? null : labels.get("runId");
        if (runId == null) {
            return null;
        }

        try {
            return UUID.fromString(runId);
        } catch (IllegalArgumentException e) {
            log.warn("Pod Informer: invalid run id {} on pod {}", runId, pod.getMetadata().getName());
            return null;
        }
    }

    private Run getRun(Pod pod) {
        UUID id = getRunId(pod);
        if (id == null) {
            return null;
        }

        Optional<Run> run = runRepository.findById(id);
        if (run.isEmpty()) {
            log.warn("Pod Informer: run {} not found", id);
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
