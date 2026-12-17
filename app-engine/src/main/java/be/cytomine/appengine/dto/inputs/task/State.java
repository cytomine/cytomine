package be.cytomine.appengine.dto.inputs.task;

import java.util.Objects;
import java.util.Optional;

import be.cytomine.appengine.states.TaskRunState;

public record State(TaskRunState desired, Optional<String> reason) {
    public State {
        reason = Objects.requireNonNullElse(reason, Optional.empty());
    }

    public State(TaskRunState desired) {
        this(desired, Optional.empty());
    }
}
