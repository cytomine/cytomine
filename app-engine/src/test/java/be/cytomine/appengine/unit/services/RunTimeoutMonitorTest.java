package be.cytomine.appengine.unit.services;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import be.cytomine.appengine.handlers.SchedulerHandler;
import be.cytomine.appengine.models.task.Run;
import be.cytomine.appengine.models.task.RunEventParams;
import be.cytomine.appengine.repositories.RunRepository;
import be.cytomine.appengine.services.RunEventService;
import be.cytomine.appengine.services.RunTimeoutMonitor;
import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.TaskRunState;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class RunTimeoutMonitorTest {

    private static final Set<TaskRunState> QUEUE_STATES = Set.of(TaskRunState.QUEUING, TaskRunState.QUEUED);

    private static final Set<TaskRunState> START_STATES = Set.of(TaskRunState.PENDING);

    private static final Set<TaskRunState> LAUNCH_STATES = Set.of(TaskRunState.CREATED, TaskRunState.PROVISIONED);

    @Mock
    private RunRepository runRepository;

    @Mock
    private SchedulerHandler schedulerHandler;

    @Mock
    private RunEventService runEventService;

    @InjectMocks
    private RunTimeoutMonitor runTimeoutMonitor;

    @BeforeEach
    public void setUp() {
        ReflectionTestUtils.setField(runTimeoutMonitor, "queueTimeout", Duration.ofMinutes(5));
        ReflectionTestUtils.setField(runTimeoutMonitor, "startTimeout", Duration.ofMinutes(30));
        ReflectionTestUtils.setField(runTimeoutMonitor, "launchTimeout", Duration.ofHours(1));
    }

    @DisplayName("Use the queue timeout for queued runs and the start timeout for pending runs")
    @Test
    public void failStaleRunsShouldUseTimeoutPerState() {
        ArgumentCaptor<LocalDateTime> queueCutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> startCutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        when(runRepository.findStaleRuns(eq(QUEUE_STATES), queueCutoff.capture())).thenReturn(List.of());
        when(runRepository.findStaleRuns(eq(START_STATES), startCutoff.capture())).thenReturn(List.of());

        LocalDateTime before = LocalDateTime.now();
        runTimeoutMonitor.failStaleRuns();
        LocalDateTime after = LocalDateTime.now();

        assertTrue(!queueCutoff.getValue().isBefore(before.minusMinutes(5)));
        assertTrue(!queueCutoff.getValue().isAfter(after.minusMinutes(5)));
        assertTrue(!startCutoff.getValue().isBefore(before.minusMinutes(30)));
        assertTrue(!startCutoff.getValue().isAfter(after.minusMinutes(30)));
    }

    @DisplayName("Fail stale runs and delete their pods")
    @Test
    public void failStaleRunsShouldFailRunAndDeletePod() throws Exception {
        Run queued = new Run(UUID.randomUUID(), TaskRunState.QUEUED, null);
        Run pending = new Run(UUID.randomUUID(), TaskRunState.PENDING, null);
        when(runRepository.findStaleRuns(eq(QUEUE_STATES), any())).thenReturn(List.of(queued));
        when(runRepository.findStaleRuns(eq(START_STATES), any())).thenReturn(List.of(pending));

        runTimeoutMonitor.failStaleRuns();

        assertEquals(TaskRunState.FAILED, queued.getState());
        assertEquals(TaskRunState.FAILED, pending.getState());
        verify(runRepository).saveAndFlush(queued);
        verify(runRepository).saveAndFlush(pending);
        verify(schedulerHandler).deleteRun(queued);
        verify(schedulerHandler).deleteRun(pending);
        verify(runEventService).record(queued.getId(), RunEventCode.QUEUE_TIMEOUT, timeout("PT5M"));
        verify(runEventService).record(pending.getId(), RunEventCode.START_TIMEOUT, timeout("PT30M"));
    }

    @DisplayName("Skip a run that was updated concurrently")
    @Test
    public void failStaleRunsShouldSkipConcurrentlyUpdatedRun() throws Exception {
        Run queued = new Run(UUID.randomUUID(), TaskRunState.QUEUED, null);
        when(runRepository.findStaleRuns(eq(QUEUE_STATES), any())).thenReturn(List.of(queued));
        when(runRepository.findStaleRuns(eq(START_STATES), any())).thenReturn(List.of());
        when(runRepository.saveAndFlush(queued))
            .thenThrow(new ObjectOptimisticLockingFailureException(Run.class, queued.getId()));

        runTimeoutMonitor.failStaleRuns();

        verify(schedulerHandler, never()).deleteRun(queued);
    }

    @DisplayName("Fail runs that were never started without trying to delete a pod")
    @Test
    public void failStaleRunsShouldFailRunsNeverStarted() throws Exception {
        Run created = new Run(UUID.randomUUID(), TaskRunState.CREATED, null);
        when(runRepository.findStaleRuns(eq(QUEUE_STATES), any())).thenReturn(List.of());
        when(runRepository.findStaleRuns(eq(START_STATES), any())).thenReturn(List.of());
        when(runRepository.findStaleRuns(eq(LAUNCH_STATES), any())).thenReturn(List.of(created));

        runTimeoutMonitor.failStaleRuns();

        assertEquals(TaskRunState.FAILED, created.getState());
        verify(runRepository).saveAndFlush(created);
        verify(runEventService).record(created.getId(), RunEventCode.LAUNCH_TIMEOUT, timeout("PT1H"));
        verify(schedulerHandler, never()).deleteRun(any());
    }

    private static RunEventParams timeout(String value) {
        return RunEventParams.builder().timeout(value).build();
    }
}
