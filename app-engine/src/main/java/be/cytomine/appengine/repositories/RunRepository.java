package be.cytomine.appengine.repositories;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import be.cytomine.appengine.models.task.Run;
import be.cytomine.appengine.models.task.Task;
import be.cytomine.appengine.states.TaskRunState;

@Repository
public interface RunRepository extends JpaRepository<Run, UUID> {
    List<Run> findAllByTask(Task task);

    @Query("SELECT r FROM Run r WHERE r.state IN :states "
        + "AND COALESCE(r.lastStateTransitionAt, r.createdAt) < :cutoff")
    List<Run> findStaleRuns(
        @Param("states") Collection<TaskRunState> states,
        @Param("cutoff") LocalDateTime cutoff
    );
}
