package be.cytomine.appengine.services;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import be.cytomine.appengine.exceptions.SchedulingException;
import be.cytomine.appengine.handlers.SchedulerHandler;
import be.cytomine.appengine.models.task.Run;
import be.cytomine.appengine.models.task.RunEventParams;
import be.cytomine.appengine.repositories.RunRepository;
import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.TaskRunState;

@Slf4j
@Service
@Profile("!test")
@RequiredArgsConstructor
public class RunTimeoutMonitor {

    private static final Set<TaskRunState> QUEUE_STATES = Set.of(
        TaskRunState.QUEUING,
        TaskRunState.QUEUED
    );

    private static final Set<TaskRunState> START_STATES = Set.of(
        TaskRunState.PENDING
    );

    private static final Set<TaskRunState> LAUNCH_STATES = Set.of(
        TaskRunState.CREATED,
        TaskRunState.PROVISIONED
    );

    private final RunRepository runRepository;

    private final SchedulerHandler schedulerHandler;

    private final RunEventService runEventService;

    @Value("${scheduler.run.queue-timeout:PT5M}")
    private Duration queueTimeout;

    @Value("${scheduler.run.start-timeout:PT30M}")
    private Duration startTimeout;

    @Value("${scheduler.run.launch-timeout:PT1H}")
    private Duration launchTimeout;

    @Scheduled(
        fixedDelayString = "${scheduler.run.timeout-check-interval:PT1M}",
        initialDelayString = "${scheduler.run.timeout-check-interval:PT1M}"
    )
    public void failStaleRuns() {
        failRunsWaitingLongerThan(QUEUE_STATES, queueTimeout, RunEventCode.QUEUE_TIMEOUT, true);
        failRunsWaitingLongerThan(START_STATES, startTimeout, RunEventCode.START_TIMEOUT, true);
        failRunsWaitingLongerThan(LAUNCH_STATES, launchTimeout, RunEventCode.LAUNCH_TIMEOUT, false);
    }

    private void failRunsWaitingLongerThan(
        Set<TaskRunState> states,
        Duration timeout,
        RunEventCode reason,
        boolean hasPod
    ) {
        LocalDateTime cutoff = LocalDateTime.now().minus(timeout);
        List<Run> staleRuns = runRepository.findStaleRuns(states, cutoff);

        for (Run run : staleRuns) {
            log.warn(
                "Run Timeout Monitor: run {} stayed in {} longer than {}, marking as FAILED",
                run.getId(),
                run.getState(),
                timeout
            );

            try {
                run.setState(TaskRunState.FAILED);
                runRepository.saveAndFlush(run);
            } catch (OptimisticLockingFailureException e) {
                log.info("Run Timeout Monitor: run {} changed concurrently, skipping", run.getId());
                continue;
            }
            runEventService.record(run.getId(), reason, RunEventParams.builder().timeout(timeout.toString()).build());

            if (!hasPod) {
                continue;
            }

            try {
                schedulerHandler.deleteRun(run);
            } catch (SchedulingException e) {
                log.warn("Run Timeout Monitor: could not delete pod of run {}: {}", run.getId(), e.getMessage());
            }
        }
    }
}
