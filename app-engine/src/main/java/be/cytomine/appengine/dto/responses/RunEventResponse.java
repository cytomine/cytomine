package be.cytomine.appengine.dto.responses;

import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import be.cytomine.appengine.models.task.RunEvent;
import be.cytomine.appengine.models.task.RunEventDetails;
import be.cytomine.appengine.models.task.RunEventParams;
import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.RunEventLevel;

public record RunEventResponse(
    UUID id,
    Instant createdAt,
    RunEventLevel level,
    RunEventCode code,
    RunEventParams params,
    @JsonInclude(JsonInclude.Include.NON_NULL) RunEventDetails details
) {
    public static RunEventResponse from(RunEvent event, boolean includeDetails) {
        RunEventDetails details = null;
        if (includeDetails) {
            details = event.getDetails() == null ? RunEventDetails.none() : event.getDetails();
        }

        return new RunEventResponse(
            event.getId(),
            event.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant(),
            event.getLevel(),
            event.getCode(),
            event.getParams() == null ? RunEventParams.none() : event.getParams(),
            details
        );
    }
}
