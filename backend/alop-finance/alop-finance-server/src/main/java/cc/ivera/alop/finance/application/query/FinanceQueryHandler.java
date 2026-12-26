package cc.ivera.alop.finance.application.query;

import cc.ivera.alop.finance.api.dto.CollectionDto;
import cc.ivera.alop.finance.api.dto.Finance360Dto;
import cc.ivera.alop.finance.api.dto.ReceivableDto;
import cc.ivera.alop.finance.application.assembler.FinanceAssembler;
import cc.ivera.alop.finance.domain.allocation.PaymentAllocation;
import cc.ivera.alop.finance.domain.collection.CollectionRecord;
import cc.ivera.alop.finance.domain.model.FinanceErrors;
import cc.ivera.alop.finance.domain.receivable.Receivable;
import cc.ivera.alop.finance.domain.repository.AllocationRepository;
import cc.ivera.alop.finance.domain.repository.CollectionRepository;
import cc.ivera.alop.finance.domain.repository.ReceivableRepository;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class FinanceQueryHandler {

  private final ReceivableRepository receivables;
  private final CollectionRepository collections;
  private final AllocationRepository allocations;

  public FinanceQueryHandler(
      ReceivableRepository receivables, CollectionRepository collections, AllocationRepository allocations) {
    this.receivables = Objects.requireNonNull(receivables, "receivables must not be null");
    this.collections = Objects.requireNonNull(collections, "collections must not be null");
    this.allocations = Objects.requireNonNull(allocations, "allocations must not be null");
  }

  public Finance360Dto finance360(FinanceQueries.Finance360Query query) {
    List<Receivable> receivableRows = receivables.findReceivablesByCustomer(query.tenantId(), query.customerId());
    List<CollectionRecord> collectionRows = collections.findCollectionsByCustomer(query.tenantId(), query.customerId());
    BigDecimal outstanding = receivableRows.stream()
        .map(r -> r.outstandingAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal unallocated = collectionRows.stream()
        .map(c -> c.unallocatedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    return new Finance360Dto(
        query.tenantId(), query.customerId(), outstanding, unallocated, BigDecimal.ZERO,
        receivableRows.stream().map(FinanceAssembler::toDto).toList(),
        collectionRows.stream().map(FinanceAssembler::toDto).toList());
  }

  public FinanceQueries.ReceivableAgingView receivableAging(FinanceQueries.ReceivableAgingQuery query) {
    LocalDate asOf = query.asOfDate() == null ? LocalDate.now() : query.asOfDate();
    Map<String, List<Receivable>> grouped = new LinkedHashMap<>();
    grouped.put("CURRENT", new ArrayList<>());
    grouped.put("1_30", new ArrayList<>());
    grouped.put("31_60", new ArrayList<>());
    grouped.put("61_90", new ArrayList<>());
    grouped.put("90_PLUS", new ArrayList<>());
    for (Receivable r : receivables.findReceivablesByCustomer(query.tenantId(), query.customerId())) {
      if (r.outstandingAmount.signum() <= 0) {
        continue;
      }
      long overdueDays = ChronoUnit.DAYS.between(r.dueDate, asOf);
      String bucket;
      if (overdueDays <= 0) bucket = "CURRENT";
      else if (overdueDays <= 30) bucket = "1_30";
      else if (overdueDays <= 60) bucket = "31_60";
      else if (overdueDays <= 90) bucket = "61_90";
      else bucket = "90_PLUS";
      grouped.get(bucket).add(r);
    }
    List<FinanceQueries.AgingBucket> buckets = new ArrayList<>();
    for (Map.Entry<String, List<Receivable>> e : grouped.entrySet()) {
      BigDecimal amount = e.getValue().stream()
          .map(r -> r.outstandingAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
      buckets.add(new FinanceQueries.AgingBucket(e.getKey(), e.getValue().size(), amount));
    }
    return new FinanceQueries.ReceivableAgingView(query.tenantId(), query.customerId(), asOf, buckets);
  }

  public List<CollectionDto> collectionUnallocated(FinanceQueries.CollectionUnallocatedQuery query) {
    return collections.findCollectionsByCustomer(query.tenantId(), query.customerId()).stream()
        .filter(c -> c.unallocatedAmount.signum() > 0)
        .map(FinanceAssembler::toDto).toList();
  }

  public FinanceQueries.InvoiceEligibilityView invoiceEligibility(
      FinanceQueries.InvoiceEligibilityQuery query) {
    PaymentAllocation allocation = allocations.findAllocation(query.tenantId(), query.allocationId())
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    boolean invoiceable = "POSTED".equals(allocation.status.name());
    return new FinanceQueries.InvoiceEligibilityView(
        allocation.id, allocation.receivableId, allocation.allocationAmount, invoiceable);
  }

  public List<ReceivableDto> listReceivables(long tenantId, long customerId) {
    return receivables.findReceivablesByCustomer(tenantId, customerId).stream()
        .map(FinanceAssembler::toDto).toList();
  }

  public java.util.Optional<ReceivableDto> findReceivable(long tenantId, long receivableId) {
    return receivables.findReceivable(tenantId, receivableId).map(FinanceAssembler::toDto);
  }
}
