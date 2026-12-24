package com.company.alop.ap.application.query;

import com.company.alop.ap.api.client.ApClient;
import com.company.alop.ap.api.enums.PayoutStatus;
import com.company.alop.ap.domain.policy.PayableAgingPolicy;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Read-side projections for AP queries and reports. */
public final class ApQueryViews {
  private ApQueryViews() {}

  public record PayableDetailView(
      ApClient.PayableDto payable,
      boolean closed) {}

  public record PayableAgingBucketView(
      PayableAgingPolicy.Bucket bucket,
      int count,
      BigDecimal totalOutstanding) {}

  public record PayableAgingReport(
      long tenantId,
      LocalDate asOf,
      String currency,
      BigDecimal grandTotalOutstanding,
      List<PayableAgingBucketView> buckets) {}

  public record PayoutExceptionView(
      String payoutNo,
      long paymentRequestId,
      String channel,
      PayoutStatus status,
      boolean lateSuccess,
      Instant unknownSince,
      int queryCount) {}

  public record Ap360View(
      long tenantId,
      long supplierId,
      List<ApClient.PayableDto> payables,
      List<ApClient.PaymentRequestDto> paymentRequests,
      BigDecimal totalOutstanding) {}
}
