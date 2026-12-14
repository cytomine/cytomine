package be.cytomine.service.appengine;

import lombok.Getter;

import be.cytomine.domain.appengine.InputPreparationFailure;

@Getter
public class InputPreparationException extends RuntimeException {

    private final InputPreparationFailure reason;

    public InputPreparationException(InputPreparationFailure reason, Throwable cause) {
        super("Input preparation failed: " + reason, cause);
        this.reason = reason;
    }

    public InputPreparationException(InputPreparationFailure reason) {
        this(reason, null);
    }
}
