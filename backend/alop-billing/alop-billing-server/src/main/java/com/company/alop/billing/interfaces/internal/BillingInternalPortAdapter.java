package com.company.alop.billing.interfaces.internal;

import com.company.alop.billing.application.service.BillingService;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

public final class BillingInternalPortAdapter implements BillingInternalPort {

  private final BillingService billingService;

  public BillingInternalPortAdapter(BillingService billingService) {
    this.billingService = Objects.requireNonNull(billingService, "billingService must not be null");
  }

  @Override
  public Optional<BillingService.BillRecord> findBill(long tenantId, long billId) throws SQLException {
    return billingService.findBill(tenantId, billId);
  }

  @Override
  public BillingService.UtilityPreviewResult previewUtilityCharge(long tenantId, long usagePeriodId)
      throws SQLException {
    return billingService.previewUtilityCharge(tenantId, usagePeriodId);
  }

  @Override
  public BillingService.PropertyFeePreviewResult previewPropertyManagementFee(
      long tenantId, long agreementId, long ruleId, LocalDate periodStart, LocalDate periodEnd)
      throws SQLException {
    return billingService.previewPropertyManagementFee(tenantId, agreementId, ruleId, periodStart, periodEnd);
  }
}
