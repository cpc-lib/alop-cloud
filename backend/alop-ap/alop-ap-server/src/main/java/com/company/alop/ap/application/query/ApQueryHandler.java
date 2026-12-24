package com.company.alop.ap.application.query;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.application.assembler.ApAssembler;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.policy.PayableAgingPolicy;
import com.company.alop.ap.domain.repository.PayableRepository;
import com.company.alop.ap.domain.service.PayableClosureService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Tenant-isolated AP query handler providing payable detail and aging reports.
 */
public class ApQueryHandler {
  private final PayableRepository payableRepository;
  private final PayableAgingPolicy agingPolicy = new PayableAgingPolicy();
  private final PayableClosureService closureService = new PayableClosureService();

  public ApQueryHandler(PayableRepository payableRepository) {
    this.payableRepository = Objects.requireNonNull(payableRepository, "payableRepository must not be null");
  }

  public Optional<ApQueryViews.PayableDetailView> getPayable(
      ApQueries.GetPayableQuery query, boolean hasUnknownPayout, boolean hasActiveReservation) {
    Objects.requireNonNull(query, "query must not be null");
    return payableRepository.findById(query.tenantId(), query.payableId())
        .filter(p -> p.tenantId() == query.tenantId())
        .map(p -> new ApQueryViews.PayableDetailView(
            ApAssembler.toPayableDto(p),
            closureService.isPayableClosed(p, hasUnknownPayout, hasActiveReservation)));
  }

  public ApQueryViews.PayableAgingReport buildAgingReport(
      long tenantId, LocalDate asOf, String currency, List<Payable> payables) {
    Objects.requireNonNull(asOf, "asOf must not be null");
    Objects.requireNonNull(payables, "payables must not be null");
    Map<PayableAgingPolicy.Bucket, BigDecimal> totals = new EnumMap<>(PayableAgingPolicy.Bucket.class);
    Map<PayableAgingPolicy.Bucket, Integer> counts = new EnumMap<>(PayableAgingPolicy.Bucket.class);
    for (PayableAgingPolicy.Bucket bucket : PayableAgingPolicy.Bucket.values()) {
      totals.put(bucket, BigDecimal.ZERO.setScale(2));
      counts.put(bucket, 0);
    }
    BigDecimal grandTotal = BigDecimal.ZERO.setScale(2);
    for (Payable p : payables) {
      if (p.tenantId() != tenantId) {
        continue;
      }
      if (p.status() == PayableStatus.PAID
          || p.status() == PayableStatus.CANCELLED
          || p.status() == PayableStatus.WRITTEN_OFF) {
        continue;
      }
      if (!p.originalAmount().currency().equalsIgnoreCase(currency)) {
        continue;
      }
      PayableAgingPolicy.Bucket bucket = agingPolicy.classify(p.dueDate(), asOf);
      BigDecimal outstanding = p.outstandingAmount().amount();
      totals.put(bucket, totals.get(bucket).add(outstanding));
      counts.put(bucket, counts.get(bucket) + 1);
      grandTotal = grandTotal.add(outstanding);
    }
    List<ApQueryViews.PayableAgingBucketView> buckets = new ArrayList<>();
    for (PayableAgingPolicy.Bucket bucket : PayableAgingPolicy.Bucket.values()) {
      buckets.add(new ApQueryViews.PayableAgingBucketView(
          bucket, counts.get(bucket), totals.get(bucket)));
    }
    return new ApQueryViews.PayableAgingReport(tenantId, asOf, currency, grandTotal, buckets);
  }
}
