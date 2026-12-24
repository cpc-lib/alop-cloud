package com.company.alop.ap.application.assembler;

import com.company.alop.ap.api.client.ApClient;
import com.company.alop.ap.domain.model.PayableAvailability;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.supplier.Supplier;
import java.util.Objects;

/** Pure assemblers mapping AP domain aggregates to API DTOs and read models. */
public final class ApAssembler {
  private ApAssembler() {}

  public static ApClient.SupplierDto toSupplierDto(Supplier supplier) {
    Objects.requireNonNull(supplier, "supplier must not be null");
    return new ApClient.SupplierDto(
        supplier.id(),
        supplier.tenantId(),
        supplier.supplierNo(),
        supplier.supplierName(),
        supplier.supplierType().name(),
        supplier.taxNo(),
        supplier.bankName(),
        supplier.status().name(),
        supplier.version());
  }

  public static ApClient.PayableDto toPayableDto(Payable payable) {
    Objects.requireNonNull(payable, "payable must not be null");
    return new ApClient.PayableDto(
        payable.id(),
        payable.tenantId(),
        payable.payableNo(),
        payable.supplierId(),
        payable.sourceType(),
        payable.sourceId(),
        payable.originalAmount().currency(),
        payable.payableAmount().amount(),
        payable.paidAmount().amount(),
        payable.outstandingAmount().amount(),
        payable.dueDate(),
        payable.status(),
        payable.version());
  }

  public static ApClient.PaymentRequestDto toPaymentRequestDto(PaymentRequest request) {
    Objects.requireNonNull(request, "request must not be null");
    return new ApClient.PaymentRequestDto(
        request.id(),
        request.tenantId(),
        request.requestNo(),
        request.supplierId(),
        request.currency(),
        request.requestedAmount().amount(),
        request.status(),
        request.version());
  }

  public static PayableAvailability toAvailability(Payable payable) {
    Objects.requireNonNull(payable, "payable must not be null");
    return new PayableAvailability(
        payable.id(), payable.supplierId(), payable.outstandingAmount(), payable.status());
  }
}
