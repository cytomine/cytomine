--liquibase formatted sql
--changeset cytomine:2026-12-01-sample-per-pixel-default
ALTER TABLE abstract_image ALTER COLUMN sample_per_pixel DROP DEFAULT;
