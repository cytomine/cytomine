package be.cytomine.appengine.dto.inputs.task;

import be.cytomine.appengine.states.TaskRunState;

public record State(TaskRunState desired, String reason) {
    public State(TaskRunState desired) {
        this(desired, null);
    }
}
