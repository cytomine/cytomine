package be.cytomine.service.appengine;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import be.cytomine.domain.appengine.TaskRun;
import be.cytomine.domain.appengine.TaskRunEvent;
import be.cytomine.domain.appengine.TaskRunEventCode;
import be.cytomine.repository.appengine.TaskRunEventRepository;

@Slf4j
@Service
public class TaskRunEventService {

    private final TaskRunEventRepository taskRunEventRepository;

    private final TransactionTemplate transactionTemplate;

    public TaskRunEventService(
        TaskRunEventRepository taskRunEventRepository,
        PlatformTransactionManager transactionManager
    ) {
        this.taskRunEventRepository = taskRunEventRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void record(TaskRun taskRun, TaskRunEventCode code, Map<String, Object> params) {
        record(taskRun, code, params, Map.of());
    }

    public void record(
        TaskRun taskRun,
        TaskRunEventCode code,
        Map<String, Object> params,
        Map<String, Object> details
    ) {
        if (taskRun == null || code == null) {
            return;
        }

        Map<String, Object> safeParams = params == null ? new HashMap<>() : new HashMap<>(params);
        Map<String, Object> safeDetails = details == null ? new HashMap<>() : new HashMap<>(details);
        Instant createdAt = Instant.now();
        logEvent(taskRun, code, safeParams, safeDetails);

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    save(taskRun, code, safeParams, safeDetails, createdAt);
                }
            });
            return;
        }

        save(taskRun, code, safeParams, safeDetails, createdAt);
    }

    public List<TaskRunEvent> getEvents(TaskRun taskRun) {
        return taskRunEventRepository.findAllByTaskRunOrderByCreatedAtAsc(taskRun);
    }

    private void save(
        TaskRun taskRun,
        TaskRunEventCode code,
        Map<String, Object> params,
        Map<String, Object> details,
        Instant createdAt
    ) {
        try {
            transactionTemplate.executeWithoutResult(status -> {
                boolean alreadyRecorded = taskRunEventRepository.findAllByTaskRunAndCode(taskRun, code)
                    .stream()
                    .anyMatch(event -> Objects.equals(normalize(event.getParams()), normalize(params)));
                if (alreadyRecorded) {
                    return;
                }

                TaskRunEvent event = new TaskRunEvent();
                event.setTaskRun(taskRun);
                event.setCreatedAt(createdAt);
                event.setLevel(code.getLevel());
                event.setCode(code);
                event.setParams(params);
                event.setDetails(details);
                taskRunEventRepository.saveAndFlush(event);
            });
        } catch (RuntimeException e) {
            log.warn("Task run events: could not record {} for task run {}: {}", code, taskRun.getId(), e.getMessage());
        }
    }

    private void logEvent(
        TaskRun taskRun,
        TaskRunEventCode code,
        Map<String, Object> params,
        Map<String, Object> details
    ) {
        if ("ERROR".equals(code.getLevel())) {
            log.error("Task run {}: {} {} {}", taskRun.getTaskRunId(), code, params, details);
        } else {
            log.info("Task run {}: {} {} {}", taskRun.getTaskRunId(), code, params, details);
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
