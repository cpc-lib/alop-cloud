package com.company.alop.infra.domain.repository;

import com.company.alop.infra.api.enums.IntegrationTaskStatus;
import com.company.alop.infra.domain.integrationtask.IntegrationTask;
import java.util.List;
import java.util.Optional;

/** Domain repository port for {@link IntegrationTask}. */
public interface IntegrationTaskRepository {

    IntegrationTask save(IntegrationTask task, Integer expectedVersion);

    Optional<IntegrationTask> findById(long tenantId, long taskId);

    List<IntegrationTask> listByTenant(long tenantId, IntegrationTaskStatus statusFilter);
}
