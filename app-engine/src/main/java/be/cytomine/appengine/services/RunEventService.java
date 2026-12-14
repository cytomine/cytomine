package be.cytomine.appengine.services;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import be.cytomine.appengine.models.task.RunEvent;
import be.cytomine.appengine.repositories.RunEventRepository;
import be.cytomine.appengine.states.RunEventCode;

@Slf4j
@Service
public class RunEventService {

    private final RunEventRepository runEventRepository;

    private final TransactionTemplate transactionTemplate;

    public RunEventService(RunEventRepository runEventRepository, PlatformTransactionManager transactionManager) {
        this.runEventRepository = runEventRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void record(UUID runId, RunEventCode code) {
        record(runId, code, Map.of());
    }

    public void record(UUID runId, RunEventCode code, Map<String, Object> params) {
        record(runId, code, params, Map.of());
    }

    public void record(UUID runId, RunEventCode code, Map<String, Object> params, Map<String, Object> details) {
        if (runId == null || code == null) {
            return;
        }

        Map<String, Object> safeParams = params == null ? new HashMap<>() : new HashMap<>(params);
        Map<String, Object> safeDetails = details == null ? new HashMap<>() : new HashMap<>(details);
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
        Map<String, Object> params,
        Map<String, Object> details,
        LocalDateTime createdAt
    ) {
        try {
            transactionTemplate.executeWithoutResult(status -> {
                boolean alreadyRecorded = runEventRepository.findAllByRunIdAndCode(runId, code)
                    .stream()
                    .anyMatch(event -> Objects.equals(normalize(event.getParams()), normalize(params)));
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

    private void logEvent(UUID runId, RunEventCode code, Map<String, Object> params, Map<String, Object> details) {
        switch (code.getLevel()) {
            case ERROR -> log.error("Run {}: {} {} {}", runId, code, params, details);
            case WARNING -> log.warn("Run {}: {} {} {}", runId, code, params, details);
            default -> log.info("Run {}: {} {} {}", runId, code, params, details);
        }
    }

    private Map<String, String> normalize(Map<String, Object> params) {
        Map<String, String> normalized = new HashMap<>();
        if (params != null) {
            params.forEach((key, value) -> normalized.put(key, String.valueOf(value)));
        }
        return normalized;
    }
}
