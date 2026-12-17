package be.cytomine.domain.appengine;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum TaskRunEventCode {
    INPUT_PREPARATION_FAILED("ERROR"),
    APP_ENGINE_UNAVAILABLE("ERROR"),
    RESULTS_IMPORTED("INFO"),
    RESULTS_IMPORT_FAILED("ERROR");

    private final String level;
}
