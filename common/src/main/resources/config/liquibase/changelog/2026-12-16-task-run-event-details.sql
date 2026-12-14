--liquibase formatted sql

--changeset cytomine:add-task-run-event-details
ALTER TABLE task_run_event
    ADD COLUMN IF NOT EXISTS details JSONB;
