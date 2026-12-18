package org.cytomine.common.repository.model.stat.payload;

import com.fasterxml.jackson.annotation.JsonInclude;

public record StatTerm(Long id, String name, String color, long count) {

    @JsonInclude
    String key() {
        return name;
    }
}
