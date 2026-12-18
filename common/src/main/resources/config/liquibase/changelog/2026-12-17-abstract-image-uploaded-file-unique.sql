--liquibase formatted sql
--changeset cytomine:2026-12-17-abstract-image-uploaded-file-unique
ALTER TABLE abstract_image ADD CONSTRAINT abstract_image_uploaded_file_id_unique UNIQUE (uploaded_file_id);
