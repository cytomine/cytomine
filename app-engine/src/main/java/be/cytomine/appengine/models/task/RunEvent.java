package be.cytomine.appengine.models.task;

import java.time.LocalDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import be.cytomine.appengine.states.RunEventCode;
import be.cytomine.appengine.states.RunEventLevel;

@Entity
@Table(
    name = "run_event",
    indexes = @Index(name = "idx_run_event_run_id_created_at", columnList = "run_id, created_at")
)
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

    @Convert(converter = RunEventLevelConverter.class)
    @Column(name = "level", nullable = false, updatable = false, length = 16)
    private RunEventLevel level;

    @Convert(converter = RunEventCodeConverter.class)
    @Column(name = "code", nullable = false, updatable = false, length = 64)
    private RunEventCode code;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "params", columnDefinition = "jsonb")
    private RunEventParams params = RunEventParams.none();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb")
    private RunEventDetails details = RunEventDetails.none();

    public RunEvent(
        UUID id,
        UUID runId,
        LocalDateTime createdAt,
        RunEventLevel level,
        RunEventCode code,
        RunEventParams params
    ) {
        this(id, runId, createdAt, level, code, params, RunEventDetails.none());
    }
}
