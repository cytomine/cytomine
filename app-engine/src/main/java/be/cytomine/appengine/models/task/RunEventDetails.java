package be.cytomine.appengine.models.task;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RunEventDetails(
    String pod,
    String node,
    String container,
    String image,
    Integer exitCode,
    String phase,
    String reason,
    String message,
    String schedulerMessage,
    String error
) {
    public static RunEventDetails none() {
        return RunEventDetails.builder().build();
    }
}
