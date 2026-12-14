--liquibase formatted sql

--changeset cytomine:create-task-run-event
CREATE TABLE IF NOT EXISTS task_run_event (
    id          BIGSERIAL PRIMARY KEY,
    task_run_id BIGINT       NOT NULL,
    created_at  TIMESTAMP    NOT NULL,
    level       VARCHAR(16)  NOT NULL,
    code        VARCHAR(64)  NOT NULL,
    params      JSONB,
    CONSTRAINT fk_task_run_event_task_run
        FOREIGN KEY (task_run_id)
        REFERENCES task_run(id)
        ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS task_run_event_task_run_id_index ON task_run_event (task_run_id, created_at);
