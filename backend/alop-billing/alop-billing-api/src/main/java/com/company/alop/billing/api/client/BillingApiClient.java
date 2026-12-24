package com.company.alop.billing.api.client;

import com.company.alop.billing.api.dto.BillView;
import com.company.alop.billing.api.dto.BillingPlanView;
import com.company.alop.billing.api.dto.PropertyFeePreviewRequest;
import com.company.alop.billing.api.dto.UtilityPreviewRequest;
import java.math.BigDecimal;
import java.util.Optional;

/**
 * Contract for cross-service queries against {@code alop-billing}.
 * Implementations must propagate an authenticated tenant context and never bypass tenant isolation.
 */
public interface BillingApiClient {

  Optional<BillView> getBill(long tenantId, long billId);

  Optional<BillingPlanView> getBillingPlan(long tenantId, long agreementId, int planVersion);

  BigDecimal previewUtilityCharge(long tenantId, UtilityPreviewRequest request);

  BigDecimal previewPropertyFee(long tenantId, PropertyFeePreviewRequest request);
}
