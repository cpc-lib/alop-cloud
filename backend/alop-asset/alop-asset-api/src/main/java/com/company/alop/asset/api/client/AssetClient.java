package com.company.alop.asset.api.client;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Authoritative client contract for cross-service Asset domain queries and verifications.
 */
public interface AssetClient {

  record VerifyReservationItem(long resourceUnitId, long offeringId, Instant startTime, Instant endTime) {
    public VerifyReservationItem {
      if (resourceUnitId <= 0 || offeringId <= 0) {
        throw new IllegalArgumentException("resourceUnitId and offeringId must be positive");
      }
      if (startTime == null || endTime == null || !endTime.isAfter(startTime)) {
        throw new IllegalArgumentException("endTime must be after startTime");
      }
    }
  }

  record VerifiedReservationItemView(
      long resourceUnitId,
      long offeringId,
      BigDecimal authoritativePrice,
      String currency,
      Set<Long> conflictPeerResourceIds) {
  }

  record SaleVerifyItemView(
      long resourceUnitId,
      long assetId,
      String resourceCode,
      BigDecimal area,
      String saleStatus,
      int version,
      Set<Long> conflictPeerResourceIds) {
  }

  record AvailabilityView(boolean available, String reason, Set<Long> checkedResourceIds) {
  }

  List<VerifiedReservationItemView> verifyReservationItems(long tenantId, List<VerifyReservationItem> items);

  List<SaleVerifyItemView> verifySaleItems(long tenantId, List<Long> resourceUnitIds);

  AvailabilityView checkAvailability(long tenantId, long resourceUnitId, Instant startTime, Instant endTime);
}
