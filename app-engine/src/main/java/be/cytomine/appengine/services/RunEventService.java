package be.cytomine.appengine.services;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import be.cytomine.appengine.models.task.RunEvent;
import be.cytomine.appengine.models.task.RunEventDetails;
import be.cytomine.appengine.models.task.RunEventParams;
import be.cytomine.appengine.repositories.RunEventRepository;
import be.cytomine.appengine.states.RunEventCode;

@Slf4j
@Service
public class RunEventService {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RunEventRepository runEventRepository;

    private final TransactionTemplate transactionTemplate;

    public RunEventService(RunEventRepository runEventRepository, PlatformTransactionManager transactionManager) {
        this.runEventRepository = runEventRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void record(UUID runId, RunEventCode code) {
        record(runId, code, RunEventParams.none());
    }

    public void record(UUID runId, RunEventCode code, RunEventParams params) {
        record(runId, code, params, RunEventDetails.none());
    }

    public void record(UUID runId, RunEventCode code, RunEventParams params, RunEventDetails details) {
        if (runId == null || code == null) {
            return;
        }

        RunEventParams safeParams = params == null ? RunEventParams.none() : params;
        RunEventDetails safeDetails = details == null ? RunEventDetails.none() : details;
        LocalDateTime createdAt = LocalDateTime.now();
        logEvent(runId, code, safeParams, safeDetails);

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    save(runId, code, safeParams, safeDetails, createdAt);
                }
            });
            return;
        }

        save(runId, code, safeParams, safeDetails, createdAt);
    }

    public List<RunEvent> getEvents(UUID runId) {
        return runEventRepository.findAllByRunIdOrderByCreatedAtAsc(runId);
    }

    private void save(
        UUID runId,
        RunEventCode code,
        RunEventParams params,
        RunEventDetails details,
        LocalDateTime createdAt
    ) {
        try {
            transactionTemplate.executeWithoutResult(status -> {
                boolean alreadyRecorded = runEventRepository.findAllByRunIdAndCode(runId, code)
                    .stream()
                    .anyMatch(event -> params.equals(event.getParams()));
                if (alreadyRecorded) {
                    return;
                }

                runEventRepository.saveAndFlush(
                    new RunEvent(UUID.randomUUID(), runId, createdAt, code.getLevel(), code, params, details)
                );
            });
        } catch (RuntimeException e) {
            log.warn("Run Events: could not record {} for run {}: {}", code, runId, e.getMessage());
        }
    }

    private void logEvent(UUID runId, RunEventCode code, RunEventParams params, RunEventDetails details) {
        String paramsJson = JSON.writeValueAsString(params);
        String detailsJson = JSON.writeValueAsString(details);
        switch (code.getLevel()) {
            case ERROR -> log.error("Run {}: {} {} {}", runId, code, paramsJson, detailsJson);
            case WARNING -> log.warn("Run {}: {} {} {}", runId, code, paramsJson, detailsJson);
            default -> log.info("Run {}: {} {} {}", runId, code, paramsJson, detailsJson);
        }
    }
}
