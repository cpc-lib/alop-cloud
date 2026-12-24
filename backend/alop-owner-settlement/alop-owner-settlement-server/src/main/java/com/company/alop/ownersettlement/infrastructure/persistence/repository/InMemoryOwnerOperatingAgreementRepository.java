package com.company.alop.ownersettlement.infrastructure.persistence.repository;

import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import com.company.alop.ownersettlement.domain.repository.OwnerOperatingAgreementRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemoryOwnerOperatingAgreementRepository implements OwnerOperatingAgreementRepository {

  private final Map<String, OwnerOperatingAgreement> store = new ConcurrentHashMap<>();

  @Override
  public OwnerOperatingAgreement save(OwnerOperatingAgreement agreement) {
    store.put(agreement.tenantId() + ":" + agreement.id(), agreement);
    return agreement;
  }

  @Override
  public Optional<OwnerOperatingAgreement> findById(long tenantId, long agreementId) {
    return Optional.ofNullable(store.get(tenantId + ":" + agreementId));
  }

  @Override
  public List<OwnerOperatingAgreement> findByOwner(long tenantId, long ownerId) {
    return store.values().stream()
        .filter(a -> a.tenantId() == tenantId && a.ownerId() == ownerId)
        .toList();
  }

  @Override
  public List<OwnerOperatingAgreement> findByOwnerAndAsset(long tenantId, long ownerId, long assetId) {
    return store.values().stream()
        .filter(a -> a.tenantId() == tenantId && a.ownerId() == ownerId && a.assetId() == assetId)
        .toList();
  }
}
