package org.cytomine.common.repository.model.stat.payload;

public record StatPerTermAndImage(long imageId, Long termId, long countAnnotations) {}
