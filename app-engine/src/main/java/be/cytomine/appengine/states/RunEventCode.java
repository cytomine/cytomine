package be.cytomine.appengine.states;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum RunEventCode {
    RUN_CREATED(RunEventLevel.INFO),
    INPUT_PROVISIONED(RunEventLevel.INFO),
    INPUT_INVALID(RunEventLevel.ERROR),
    RUN_PROVISIONED(RunEventLevel.INFO),
    RUN_SUBMITTED(RunEventLevel.INFO),
    SCHEDULING_FAILED(RunEventLevel.ERROR),
    QUEUED(RunEventLevel.INFO),
    WAITING_FOR_RESOURCES(RunEventLevel.WARNING),
    SCHEDULED(RunEventLevel.INFO),
    IMAGE_PULL_FAILED(RunEventLevel.ERROR),
    CONTAINER_START_FAILED(RunEventLevel.ERROR),
    INPUT_TRANSFER_FAILED(RunEventLevel.ERROR),
    STARTED(RunEventLevel.INFO),
    TASK_EXITED(RunEventLevel.INFO),
    TASK_FAILED(RunEventLevel.ERROR),
    OUT_OF_MEMORY(RunEventLevel.ERROR),
    OUTPUTS_RECEIVED(RunEventLevel.INFO),
    OUTPUT_UNKNOWN(RunEventLevel.ERROR),
    OUTPUT_MISSING(RunEventLevel.ERROR),
    OUTPUT_INVALID(RunEventLevel.ERROR),
    OUTPUTS_REJECTED(RunEventLevel.ERROR),
    OUTPUTS_NOT_RECEIVED(RunEventLevel.ERROR),
    QUEUE_TIMEOUT(RunEventLevel.ERROR),
    START_TIMEOUT(RunEventLevel.ERROR),
    LAUNCH_TIMEOUT(RunEventLevel.ERROR),
    RUN_STOPPED(RunEventLevel.ERROR),
    CANCELLED(RunEventLevel.ERROR),
    FINISHED(RunEventLevel.INFO);

    private final RunEventLevel level;
}
