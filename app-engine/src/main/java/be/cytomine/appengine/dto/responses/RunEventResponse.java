package be.cytomine.appengine.dto.responses;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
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
    @JsonInclude(JsonInclude.Include.NON_ABSENT) Optional<RunEventDetails> details
) {
    public static RunEventResponse from(RunEvent event, boolean includeDetails) {
        return new RunEventResponse(
            event.getId(),
            event.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant(),
            event.getLevel(),
            event.getCode(),
            Optional.ofNullable(event.getParams()).orElseGet(RunEventParams::none),
            Optional.ofNullable(event.getDetails()).filter(details -> includeDetails)
        );
    }
}
