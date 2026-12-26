package cc.ivera.alop.infra.domain.repository;

import cc.ivera.alop.infra.api.enums.IntegrationTaskStatus;
import cc.ivera.alop.infra.domain.integrationtask.IntegrationTask;
import java.util.List;
import java.util.Optional;

/** Domain repository port for {@link IntegrationTask}. */
public interface IntegrationTaskRepository {

    IntegrationTask save(IntegrationTask task, Integer expectedVersion);

    Optional<IntegrationTask> findById(long tenantId, long taskId);

    List<IntegrationTask> listByTenant(long tenantId, IntegrationTaskStatus statusFilter);
}
