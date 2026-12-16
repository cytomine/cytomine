package be.cytomine.appengine.unit.services;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import be.cytomine.appengine.models.task.RunEvent;
import be.cytomine.appengine.models.task.RunEventDetails;
import be.cytomine.appengine.models.task.RunEventParams;
import be.cytomine.appengine.repositories.RunEventRepository;
import be.cytomine.appengine.services.RunEventService;
import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.RunEventLevel;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class RunEventServiceTest {

    @Mock
    private RunEventRepository runEventRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private RunEventService runEventService;

    private final UUID runId = UUID.randomUUID();

    @BeforeEach
    public void setUp() {
        runEventService = new RunEventService(runEventRepository, transactionManager);
    }

    @AfterEach
    public void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @DisplayName("Record an event with the level of its code")
    @Test
    public void recordShouldSaveEvent() {
        when(runEventRepository.findAllByRunIdAndCode(runId, RunEventCode.TASK_FAILED)).thenReturn(List.of());

        runEventService.record(runId, RunEventCode.TASK_FAILED, RunEventParams.builder().exitCode(3).build());

        ArgumentCaptor<RunEvent> captor = ArgumentCaptor.forClass(RunEvent.class);
        verify(runEventRepository).saveAndFlush(captor.capture());
        RunEvent saved = captor.getValue();
        assertEquals(runId, saved.getRunId());
        assertEquals(RunEventCode.TASK_FAILED, saved.getCode());
        assertEquals(RunEventLevel.ERROR, saved.getLevel());
        assertEquals(RunEventParams.builder().exitCode(3).build(), saved.getParams());
    }

    @DisplayName("Skip an event already recorded with the same parameters")
    @Test
    public void recordShouldSkipDuplicates() {
        RunEvent existing = new RunEvent(
            UUID.randomUUID(),
            runId,
            LocalDateTime.now(),
            RunEventLevel.INFO,
            RunEventCode.INPUT_PROVISIONED,
            name("input")
        );
        when(runEventRepository.findAllByRunIdAndCode(runId, RunEventCode.INPUT_PROVISIONED))
            .thenReturn(List.of(existing));

        runEventService.record(runId, RunEventCode.INPUT_PROVISIONED, name("input"));

        verify(runEventRepository, never()).saveAndFlush(any());
    }

    @DisplayName("Record the same code again when the parameters differ")
    @Test
    public void recordShouldKeepEventsWithDifferentParameters() {
        RunEvent existing = new RunEvent(
            UUID.randomUUID(),
            runId,
            LocalDateTime.now(),
            RunEventLevel.INFO,
            RunEventCode.INPUT_PROVISIONED,
            name("first")
        );
        when(runEventRepository.findAllByRunIdAndCode(runId, RunEventCode.INPUT_PROVISIONED))
            .thenReturn(List.of(existing));

        runEventService.record(runId, RunEventCode.INPUT_PROVISIONED, name("second"));

        verify(runEventRepository).saveAndFlush(any(RunEvent.class));
    }

    @DisplayName("Wait for the surrounding transaction to end before saving")
    @Test
    public void recordShouldDeferUntilTransactionCompletes() {
        TransactionSynchronizationManager.initSynchronization();
        when(runEventRepository.findAllByRunIdAndCode(runId, RunEventCode.RUN_CREATED)).thenReturn(List.of());

        runEventService.record(runId, RunEventCode.RUN_CREATED);
        verify(runEventRepository, never()).saveAndFlush(any());

        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        TransactionSynchronizationManager.clearSynchronization();
        synchronizations.forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(runEventRepository).saveAndFlush(any(RunEvent.class));
    }

    @DisplayName("Never fail the caller when saving an event fails")
    @Test
    public void recordShouldNotThrowWhenSavingFails() {
        when(runEventRepository.findAllByRunIdAndCode(runId, RunEventCode.FINISHED))
            .thenThrow(new IllegalStateException("database unavailable"));

        assertDoesNotThrow(() -> runEventService.record(runId, RunEventCode.FINISHED));
    }

    @DisplayName("Store the admin details next to the event")
    @Test
    public void recordShouldSaveDetails() {
        when(runEventRepository.findAllByRunIdAndCode(runId, RunEventCode.IMAGE_PULL_FAILED)).thenReturn(List.of());

        runEventService.record(
            runId,
            RunEventCode.IMAGE_PULL_FAILED,
            RunEventParams.none(),
            RunEventDetails.builder().container("task").reason("ImagePullBackOff").build()
        );

        ArgumentCaptor<RunEvent> captor = ArgumentCaptor.forClass(RunEvent.class);
        verify(runEventRepository).saveAndFlush(captor.capture());
        assertEquals(
            RunEventDetails.builder().container("task").reason("ImagePullBackOff").build(),
            captor.getValue().getDetails()
        );
    }

    private static RunEventParams name(String value) {
        return RunEventParams.builder().name(value).build();
    }
}
