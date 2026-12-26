package cc.ivera.alop.operations.domain.repository;

import cc.ivera.alop.operations.domain.maintenance.MaintenanceOrder;
import java.util.Optional;

public interface MaintenanceRepository {

  Optional<MaintenanceOrder> findMaintenance(long tenantId, long maintenanceOrderId);

  void save(MaintenanceOrder maintenanceOrder);
}
