package be.cytomine.repository.appengine;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import be.cytomine.domain.appengine.TaskRun;
import be.cytomine.domain.appengine.TaskRunEvent;
import be.cytomine.domain.appengine.TaskRunEventCode;

@Repository
public interface TaskRunEventRepository extends JpaRepository<TaskRunEvent, Long> {
    List<TaskRunEvent> findAllByTaskRunOrderByCreatedAtAsc(TaskRun taskRun);

    List<TaskRunEvent> findAllByTaskRunAndCode(TaskRun taskRun, TaskRunEventCode code);
}
