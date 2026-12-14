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
import be.cytomine.appengine.repositories.RunRepository;
import be.cytomine.appengine.states.TaskRunState;

@Slf4j
@Service
@Profile("!test")
@RequiredArgsConstructor
public class RunTimeoutMonitor {

    private static final Set<TaskRunState> WAITING_STATES = Set.of(
        TaskRunState.QUEUING,
        TaskRunState.QUEUED,
        TaskRunState.PENDING
    );

    private final RunRepository runRepository;

    private final SchedulerHandler schedulerHandler;

    @Value("${scheduler.run.start-timeout:PT30M}")
    private Duration startTimeout;

    @Scheduled(
        fixedDelayString = "${scheduler.run.timeout-check-interval:PT1M}",
        initialDelayString = "${scheduler.run.timeout-check-interval:PT1M}"
    )
    public void failRunsStuckBeforeStart() {
        LocalDateTime cutoff = LocalDateTime.now().minus(startTimeout);
        List<Run> staleRuns = runRepository.findStaleRuns(WAITING_STATES, cutoff);

        for (Run run : staleRuns) {
            log.warn(
                "Run Timeout Monitor: run {} did not start within {}, marking as FAILED",
                run.getId(),
                startTimeout
            );

            try {
                run.setState(TaskRunState.FAILED);
                runRepository.saveAndFlush(run);
            } catch (OptimisticLockingFailureException e) {
                log.info("Run Timeout Monitor: run {} changed concurrently, skipping", run.getId());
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
