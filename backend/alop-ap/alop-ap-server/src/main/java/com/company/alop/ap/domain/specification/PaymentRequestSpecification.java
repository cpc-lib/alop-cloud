package com.company.alop.ap.domain.specification;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.PayableAvailability;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Validates request item coverage against a tenant-scoped payable snapshot. */
public final class PaymentRequestSpecification {
  public void ensureSubmittable(
      PaymentRequest request,
      Collection<PayableAvailability> availablePayables,
      Set<Long> payableIdsWithActiveRequest) {
    Map<Long, PayableAvailability> byId = availablePayables.stream()
        .collect(Collectors.toMap(PayableAvailability::payableId, Function.identity()));
    for (PaymentRequestItem item : request.items()) {
      if (payableIdsWithActiveRequest.contains(item.payableId())) {
        throw new ApDomainException("AP_REQUEST_OVERLAPS_ACTIVE", "payable already has an active request");
      }
      PayableAvailability payable = byId.get(item.payableId());
      if (payable == null) {
        throw new ApDomainException("AP_PAYABLE_NOT_FOUND", "payable is not in the tenant snapshot");
      }
      if (payable.supplierId() != request.supplierId()) {
        throw new ApDomainException("AP_REQUEST_SUPPLIER_MISMATCH", "payables must share the request supplier");
      }
      if (!payable.outstandingAmount().currency().equals(request.currency())) {
        throw new ApDomainException("AP_CURRENCY_MISMATCH", "payable currency must match request currency");
      }
      if (payable.status() == PayableStatus.PAID
          || payable.status() == PayableStatus.CANCELLED
          || payable.status() == PayableStatus.WRITTEN_OFF) {
        throw new ApDomainException("AP_PAYABLE_TERMINAL", "terminal payable cannot be requested");
      }
      if (item.amount().compareTo(payable.outstandingAmount()) > 0) {
        throw new ApDomainException(
            "AP_REQUEST_ITEM_EXCEEDS_OUTSTANDING", "request item exceeds payable outstanding");
      }
    }
  }
}
