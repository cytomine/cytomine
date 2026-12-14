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
import io.fabric8.kubernetes.api.model.ContainerStateWaiting;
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

    private static final Set<String> START_FAILURE_REASONS = Set.of(
        "StartError",
        "ContainerCannotRun"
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
            runEventService.record(runId, RunEventCode.RUN_STOPPED, Map.of(), details("pod", podName(pod)));
        }
    }

    private void handle(Pod pod) {
        Run run = getRun(pod);
        if (run == null || FINAL_STATES.contains(run.getState())) {
            return;
        }

        PodStatus status = pod.getStatus();
        Optional<ContainerStatus> fatal = findFatalWaitingContainer(status);
        if (fatal.isPresent()) {
            ContainerStateWaiting waiting = fatal.get().getState().getWaiting();
            log.warn(
                "Pod Informer: pod {} cannot start, container '{}' is waiting ({}: {})",
                podName(pod),
                fatal.get().getName(),
                waiting.getReason(),
                waiting.getMessage()
            );
            RunEventCode code = IMAGE_PULL_REASONS.contains(waiting.getReason())
                ? RunEventCode.IMAGE_PULL_FAILED
                : RunEventCode.CONTAINER_START_FAILED;
            if (updateRun(pod, TaskRunState.FAILED)) {
                runEventService.record(run.getId(), code, Map.of(), details(
                    "pod", podName(pod),
                    "container", fatal.get().getName(),
                    "image", fatal.get().getImage(),
                    "reason", waiting.getReason(),
                    "message", waiting.getMessage()
                ));
                deletePod(pod);
            }
            return;
        }

        TaskRunState target = resolveState(status);
        boolean failing = target == TaskRunState.FAILED;
        if (target != null && !failing && updateRun(pod, target)) {
            Map<String, Object> podDetails = details("pod", podName(pod), "node", nodeName(pod));
            switch (target) {
                case QUEUED -> runEventService.record(run.getId(), RunEventCode.QUEUED, Map.of(), podDetails);
                case PENDING -> runEventService.record(run.getId(), RunEventCode.SCHEDULED, Map.of(), podDetails);
                default -> {
                }
            }
        }

        recordContainerEvents(run, pod, status);

        if (failing && updateRun(pod, TaskRunState.FAILED)) {
            recordFailure(run, pod, status);
        }
    }

    private void recordContainerEvents(Run run, Pod pod, PodStatus status) {
        if (status == null) {
            return;
        }

        if (isUnschedulable(status)) {
            String schedulerMessage = schedulingMessage(status);
            log.warn("Pod Informer: run {} cannot be scheduled yet: {}", run.getId(), schedulerMessage);
            runEventService.record(
                run.getId(),
                RunEventCode.WAITING_FOR_RESOURCES,
                requestedResources(run),
                details("pod", podName(pod), "schedulerMessage", schedulerMessage)
            );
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
            runEventService.record(run.getId(), RunEventCode.INPUT_TRANSFER_FAILED, Map.of(), details(
                "pod", podName(pod),
                "container", failedInit.get().getName(),
                "exitCode", terminated.getExitCode(),
                "reason", terminated.getReason(),
                "message", terminated.getMessage()
            ));
        }

        Optional<ContainerStatus> task = Optional.ofNullable(status.getContainerStatuses()).orElse(List.of())
            .stream()
            .filter(containerStatus -> TASK_CONTAINER.equals(containerStatus.getName()))
            .findFirst();
        if (task.isEmpty() || task.get().getState() == null) {
            return;
        }

        if (task.get().getState().getRunning() != null) {
            recordStarted(run, pod);
            return;
        }

        ContainerStateTerminated terminated = terminated(task.get());
        if (terminated != null) {
            recordTaskTermination(run, pod, terminated);
        }
    }

    private void recordStarted(Run run, Pod pod) {
        runEventService.record(
            run.getId(),
            RunEventCode.STARTED,
            Map.of(),
            details("pod", podName(pod), "node", nodeName(pod))
        );
    }

    private void recordTaskTermination(Run run, Pod pod, ContainerStateTerminated terminated) {
        if (START_FAILURE_REASONS.contains(terminated.getReason())) {
            log.warn(
                "Pod Informer: run {} task container could not start ({}: {})",
                run.getId(),
                terminated.getReason(),
                terminated.getMessage()
            );
            runEventService.record(run.getId(), RunEventCode.CONTAINER_START_FAILED, Map.of(), details(
                "pod", podName(pod),
                "container", TASK_CONTAINER,
                "exitCode", terminated.getExitCode(),
                "reason", terminated.getReason(),
                "message", terminated.getMessage()
            ));
            return;
        }

        recordStarted(run, pod);
        log.info(
            "Pod Informer: run {} task container terminated with code {} ({}: {})",
            run.getId(),
            terminated.getExitCode(),
            terminated.getReason(),
            terminated.getMessage()
        );
        Map<String, Object> terminationDetails = details(
            "pod", podName(pod),
            "reason", terminated.getReason(),
            "message", terminated.getMessage()
        );
        if ("OOMKilled".equals(terminated.getReason())) {
            Map<String, Object> params = new HashMap<>();
            params.put("ram", run.getTask() == null ? "" : String.valueOf(run.getTask().getRam()));
            runEventService.record(run.getId(), RunEventCode.OUT_OF_MEMORY, params, terminationDetails);
            return;
        }

        Integer exitCode = terminated.getExitCode();
        Map<String, Object> params = Map.of("exitCode", exitCode == null ? -1 : exitCode);
        RunEventCode code = Objects.equals(exitCode, 0) ? RunEventCode.TASK_EXITED : RunEventCode.TASK_FAILED;
        runEventService.record(run.getId(), code, params, terminationDetails);
    }

    private void recordFailure(Run run, Pod pod, PodStatus status) {
        String phase = status == null ? null : status.getPhase();
        Map<String, Object> failureDetails = details(
            "pod", podName(pod),
            "phase", phase,
            "reason", status == null ? null : status.getReason(),
            "message", status == null ? null : status.getMessage()
        );
        if ("Succeeded".equals(phase)) {
            runEventService.record(run.getId(), RunEventCode.OUTPUTS_NOT_RECEIVED, Map.of(), failureDetails);
            return;
        }

        boolean explained = runEventService.getEvents(run.getId())
            .stream()
            .anyMatch(event -> event.getLevel() == RunEventLevel.ERROR);
        if (!explained) {
            runEventService.record(run.getId(), RunEventCode.RUN_STOPPED, Map.of(), failureDetails);
        }
    }

    private static Map<String, Object> details(Object... keysAndValues) {
        Map<String, Object> details = new HashMap<>();
        for (int i = 0; i + 1 < keysAndValues.length; i += 2) {
            Object value = keysAndValues[i + 1];
            if (value != null && !String.valueOf(value).isBlank()) {
                details.put(String.valueOf(keysAndValues[i]), value);
            }
        }
        return details;
    }

    private static String podName(Pod pod) {
        return pod.getMetadata() == null ? null : pod.getMetadata().getName();
    }

    private static String nodeName(Pod pod) {
        return pod.getSpec() == null ? null : pod.getSpec().getNodeName();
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

    private Optional<ContainerStatus> findFatalWaitingContainer(PodStatus status) {
        if (status == null) {
            return Optional.empty();
        }

        return Stream.of(status.getInitContainerStatuses(), status.getContainerStatuses())
            .filter(Objects::nonNull)
            .flatMap(List::stream)
            .filter(containerStatus -> {
                if (containerStatus.getState() == null || containerStatus.getState().getWaiting() == null) {
                    return false;
                }
                String reason = containerStatus.getState().getWaiting().getReason();
                return IMAGE_PULL_REASONS.contains(reason) || CONTAINER_START_REASONS.contains(reason);
            })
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
