package com.company.alop.ap.application.query;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.api.enums.PaymentRequestStatus;
import java.time.LocalDate;

/** Application query contracts for the AP bounded context. */
public final class ApQueries {
  private ApQueries() {}

  public record ListSuppliersQuery(long tenantId) {}

  public record GetSupplierQuery(long tenantId, long supplierId) {}

  public record ListPayablesQuery(long tenantId, Long supplierId, PayableStatus status) {}

  public record GetPayableQuery(long tenantId, long payableId) {}

  public record ListPaymentRequestsQuery(long tenantId, PaymentRequestStatus status) {}

  public record PayableAgingQuery(long tenantId, LocalDate asOf) {}

  public record Ap360Query(long tenantId, long supplierId) {}

  public record ListPayoutExceptionsQuery(long tenantId) {}
}
