package be.cytomine.appengine.dto.responses;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import be.cytomine.appengine.models.task.RunEvent;
import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.RunEventLevel;

public record RunEventResponse(
    UUID id,
    Instant createdAt,
    RunEventLevel level,
    RunEventCode code,
    Map<String, Object> params
) {
    public static RunEventResponse from(RunEvent event) {
        return new RunEventResponse(
            event.getId(),
            event.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant(),
            event.getLevel(),
            event.getCode(),
            event.getParams() == null ? Map.of() : event.getParams()
        );
    }
}
