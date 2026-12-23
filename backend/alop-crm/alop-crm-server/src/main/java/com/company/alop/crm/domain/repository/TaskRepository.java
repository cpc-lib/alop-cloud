package com.company.alop.crm.domain.repository;

import com.company.alop.crm.domain.task.CrmTask;
import java.util.List;
import java.util.Optional;

public interface TaskRepository {

  Optional<CrmTask> findTask(long tenantId, long taskId);

  List<CrmTask> findOpenTasksByOwner(long tenantId, long ownerUserId);

  void save(CrmTask task);
}
