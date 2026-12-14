package be.cytomine.appengine.models.task;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.RunEventLevel;

@Entity
@Table(name = "run_event")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RunEvent {

    @Id
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "level", nullable = false, updatable = false)
    private RunEventLevel level;

    @Enumerated(EnumType.STRING)
    @Column(name = "code", nullable = false, updatable = false)
    private RunEventCode code;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "params", columnDefinition = "jsonb")
    private Map<String, Object> params = new HashMap<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb")
    private Map<String, Object> details = new HashMap<>();

    public RunEvent(
        UUID id,
        UUID runId,
        LocalDateTime createdAt,
        RunEventLevel level,
        RunEventCode code,
        Map<String, Object> params
    ) {
        this(id, runId, createdAt, level, code, params, new HashMap<>());
    }
}
