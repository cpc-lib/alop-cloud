package com.company.alop.ownersettlement.domain.repository;

import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import java.util.List;
import java.util.Optional;

public interface OwnerOperatingAgreementRepository {
  OwnerOperatingAgreement save(OwnerOperatingAgreement agreement);
  Optional<OwnerOperatingAgreement> findById(long tenantId, long agreementId);
  List<OwnerOperatingAgreement> findByOwner(long tenantId, long ownerId);
  List<OwnerOperatingAgreement> findByOwnerAndAsset(long tenantId, long ownerId, long assetId);
}
