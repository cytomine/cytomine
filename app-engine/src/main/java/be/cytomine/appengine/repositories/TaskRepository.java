package be.cytomine.appengine.repositories;

import java.util.Optional;
import java.util.UUID;

import jakarta.transaction.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import be.cytomine.appengine.models.task.Task;

@Repository
public interface TaskRepository extends JpaRepository<Task, UUID> {
    Task findByNamespaceAndVersion(String namespace, String version);

    @Query("SELECT t FROM Task t LEFT JOIN FETCH t.parameters WHERE t.identifier = :identifier")
    Optional<Task> findWithParametersByIdentifier(@Param("identifier") UUID identifier);

    @Transactional
    void deleteByNamespaceAndVersion(String namespace, String version);
}
