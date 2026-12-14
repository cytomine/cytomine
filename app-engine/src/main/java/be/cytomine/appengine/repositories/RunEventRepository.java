package be.cytomine.appengine.repositories;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import be.cytomine.appengine.models.task.RunEvent;
import be.cytomine.appengine.states.RunEventCode;

@Repository
public interface RunEventRepository extends JpaRepository<RunEvent, UUID> {
    List<RunEvent> findAllByRunIdOrderByCreatedAtAsc(UUID runId);

    List<RunEvent> findAllByRunIdAndCode(UUID runId, RunEventCode code);
}
