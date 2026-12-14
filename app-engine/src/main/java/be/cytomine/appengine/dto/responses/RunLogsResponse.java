package be.cytomine.appengine.dto.responses;

public record RunLogsResponse(boolean available, String content) {
    public static RunLogsResponse unavailable() {
        return new RunLogsResponse(false, "");
    }
}
