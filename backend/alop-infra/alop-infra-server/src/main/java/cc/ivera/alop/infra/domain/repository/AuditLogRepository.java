package cc.ivera.alop.infra.domain.repository;

import cc.ivera.alop.infra.api.enums.AuditCategory;
import cc.ivera.alop.infra.domain.audit.AuditEntry;
import java.util.List;
import java.util.Optional;

/**
 * Append-only domain repository port for {@link AuditEntry}.
 * Intentionally provides NO update or delete methods.
 */
public interface AuditLogRepository {

    AuditEntry append(AuditEntry entry);

    Optional<AuditEntry> findById(long tenantId, long auditId);

    List<AuditEntry> listByTenant(long tenantId, AuditCategory categoryFilter);
}
