package com.company.alop.billing.infrastructure.client;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Port for reading signed agreement snapshots from {@code alop-agreement}.
 * Billing never queries the Agreement database directly.
 */
public interface AgreementSnapshotClient {

  record AgreementSnapshot(
      long tenantId,
      long agreementId,
      int snapshotVersion,
      long customerId,
      BigDecimal chargeableAreaSnapshot,
      LocalDate startDate,
      LocalDate endDate) {}

  Optional<AgreementSnapshot> findSnapshot(long tenantId, long agreementId, int snapshotVersion);
}
