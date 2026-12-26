package cc.ivera.alop.crm.domain.repository;

import cc.ivera.alop.crm.domain.viewing.Viewing;
import java.util.List;
import java.util.Optional;

public interface ViewingRepository {

  Optional<Viewing> findViewing(long tenantId, long viewingId);

  List<Viewing> findViewingsByCustomer(long tenantId, long customerId);

  void save(Viewing viewing);
}
