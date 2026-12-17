package be.cytomine.appengine.models.task;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RunEventParams(
    String name,
    String reason,
    Integer exitCode,
    Integer cpus,
    String ram,
    Integer gpus,
    String timeout
) {
    public static RunEventParams none() {
        return RunEventParams.builder().build();
    }
}
