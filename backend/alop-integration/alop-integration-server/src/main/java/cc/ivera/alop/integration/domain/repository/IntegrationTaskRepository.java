package cc.ivera.alop.integration.domain.repository;

import cc.ivera.alop.integration.api.enums.IntegrationTaskStatus;
import cc.ivera.alop.integration.domain.integrationtask.IntegrationTask;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped repository port for {@link IntegrationTask}. */
public interface IntegrationTaskRepository {

    Optional<IntegrationTask> findById(long tenantId, long id);

    List<IntegrationTask> listByTenant(long tenantId, IntegrationTaskStatus statusFilter);

    void save(IntegrationTask task);
}
