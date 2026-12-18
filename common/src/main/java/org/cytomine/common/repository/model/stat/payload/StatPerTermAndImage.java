package org.cytomine.common.repository.model.stat.payload;

public record StatPerTermAndImage(Long imageId, long termId, long countAnnotations) {}
