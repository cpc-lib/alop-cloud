package com.company.alop.billing.interfaces.internal;

import com.company.alop.billing.application.service.BillingService;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Internal mTLS service port exposed by {@code alop-billing} for cross-service reads
 * and previews under explicit tenant scope.
 */
public interface BillingInternalPort {

  Optional<BillingService.BillRecord> findBill(long tenantId, long billId) throws SQLException;

  BillingService.UtilityPreviewResult previewUtilityCharge(long tenantId, long usagePeriodId) throws SQLException;

  BillingService.PropertyFeePreviewResult previewPropertyManagementFee(
      long tenantId, long agreementId, long ruleId, LocalDate periodStart, LocalDate periodEnd)
      throws SQLException;
}
