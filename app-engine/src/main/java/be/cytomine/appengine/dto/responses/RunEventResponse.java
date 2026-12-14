package be.cytomine.appengine.dto.responses;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import be.cytomine.appengine.models.task.RunEvent;
import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.RunEventLevel;

public record RunEventResponse(
    UUID id,
    Instant createdAt,
    RunEventLevel level,
    RunEventCode code,
    Map<String, Object> params,
    @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> details
) {
    public static RunEventResponse from(RunEvent event, boolean includeDetails) {
        Map<String, Object> details = null;
        if (includeDetails) {
            details = event.getDetails() == null ? Map.of() : event.getDetails();
        }

        return new RunEventResponse(
            event.getId(),
            event.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant(),
            event.getLevel(),
            event.getCode(),
            event.getParams() == null ? Map.of() : event.getParams(),
            details
        );
    }
}
