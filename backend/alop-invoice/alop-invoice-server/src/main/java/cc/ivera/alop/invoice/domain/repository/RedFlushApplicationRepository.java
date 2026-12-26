package cc.ivera.alop.invoice.domain.repository;

import cc.ivera.alop.invoice.domain.redflush.RedFlushApplication;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped domain repository port for {@link RedFlushApplication}. */
public interface RedFlushApplicationRepository {
  Optional<RedFlushApplication> findById(long tenantId, long redFlushApplicationId);
  List<RedFlushApplication> listUnknown(int limit);
  void save(RedFlushApplication redFlushApplication);
}
