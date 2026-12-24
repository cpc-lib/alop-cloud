package com.company.alop.asset.domain.repository;

import com.company.alop.asset.domain.offering.Offering;
import java.util.List;
import java.util.Optional;

public interface OfferingRepository {
  void save(Offering offering);

  Optional<Offering> findById(long tenantId, long offeringId);

  List<Offering> findActiveByResourceUnit(long tenantId, long resourceUnitId);
}
