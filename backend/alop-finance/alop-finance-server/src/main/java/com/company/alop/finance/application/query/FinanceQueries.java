package com.company.alop.finance.application.query;

import com.company.alop.finance.api.dto.CollectionDto;
import com.company.alop.finance.api.dto.Finance360Dto;
import com.company.alop.finance.api.dto.ReceivableDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class FinanceQueries {

  private FinanceQueries() {}

  public record Finance360Query(long tenantId, long customerId) {}

  public record ReceivableAgingQuery(long tenantId, long customerId, LocalDate asOfDate) {}

  public record CollectionUnallocatedQuery(long tenantId, long customerId) {}

  public record InvoiceEligibilityQuery(long tenantId, long allocationId) {}

  public record ReceivableAgingView(
      long tenantId, long customerId, LocalDate asOfDate, List<AgingBucket> buckets) {}

  public record AgingBucket(String bucket, int count, BigDecimal outstandingAmount) {}

  public record InvoiceEligibilityView(
      long allocationId, long receivableId, BigDecimal allocationAmount, boolean invoiceable) {}

  public record FinanceQueryResult(
      Finance360Dto finance360,
      List<CollectionDto> unallocatedCollections,
      List<ReceivableDto> receivables) {}
}
