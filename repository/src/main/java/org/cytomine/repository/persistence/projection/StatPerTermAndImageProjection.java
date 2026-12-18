package org.cytomine.repository.persistence.projection;

public interface StatPerTermAndImageProjection {
    long getImageId();

    Long getTermId();

    long getCountAnnotations();
}
