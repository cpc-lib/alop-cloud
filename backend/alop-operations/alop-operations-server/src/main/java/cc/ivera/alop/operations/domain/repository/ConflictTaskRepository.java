package cc.ivera.alop.operations.domain.repository;

import cc.ivera.alop.operations.domain.conflicttask.ConflictTask;
import java.util.List;
import java.util.Optional;

public interface ConflictTaskRepository {

  Optional<ConflictTask> findConflictTask(long tenantId, long taskId);

  List<ConflictTask> findOpenByResource(long tenantId, long resourceUnitId);

  void save(ConflictTask conflictTask);
}
