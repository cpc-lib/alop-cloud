package com.company.alop.operations.domain.repository;

import com.company.alop.operations.domain.renovation.RenovationOrder;
import java.util.List;
import java.util.Optional;

public interface RenovationRepository {

  Optional<RenovationOrder> findRenovation(long tenantId, long renovationOrderId);

  List<RenovationOrder> findByResource(long tenantId, long resourceUnitId);

  void save(RenovationOrder renovationOrder);
}
