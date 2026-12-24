package com.company.alop.ap.infrastructure.persistence.converter;

import com.company.alop.ap.api.enums.SupplierStatus;
import com.company.alop.ap.api.enums.SupplierType;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import com.company.alop.ap.domain.payout.PayoutOrder;
import com.company.alop.ap.domain.supplier.Supplier;
import com.company.alop.ap.domain.supplier.SupplierBankAccount;
import com.company.alop.ap.infrastructure.persistence.entity.PayableEntity;
import com.company.alop.ap.infrastructure.persistence.entity.PaymentRequestEntity;
import com.company.alop.ap.infrastructure.persistence.entity.PaymentRequestItemEntity;
import com.company.alop.ap.infrastructure.persistence.entity.PayoutOrderEntity;
import com.company.alop.ap.infrastructure.persistence.entity.SupplierEntity;
import java.time.Instant;
import java.util.Objects;

/**
 * Bidirectional converters between AP domain aggregates and flat persistence entities.
 * Preserves DECIMAL(18,2) scale, ciphertext/hash bank account discipline, and version metadata.
 */
public final class ApPersistenceConverter {
  private ApPersistenceConverter() {}

  public static SupplierEntity toEntity(Supplier supplier) {
    Objects.requireNonNull(supplier, "supplier must not be null");
    return new SupplierEntity(
        supplier.id(),
        supplier.tenantId(),
        supplier.supplierNo(),
        supplier.supplierName(),
        supplier.supplierType().name(),
        supplier.taxNo(),
        supplier.bankName(),
        supplier.bankAccountCiphertext(),
        supplier.bankAccountHash(),
        supplier.status().name(),
        supplier.version(),
        supplier.createdAt(),
        supplier.updatedAt());
  }

  public static Supplier toDomain(SupplierEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    SupplierBankAccount bankAccount = null;
    if (entity.bankName() != null
        || entity.bankAccountCiphertext() != null
        || entity.bankAccountHash() != null) {
      bankAccount = new SupplierBankAccount(
          entity.bankName(), entity.bankAccountCiphertext(), entity.bankAccountHash());
    }
    return Supplier.restore(
        entity.id(),
        entity.tenantId(),
        entity.supplierNo(),
        entity.supplierName(),
        SupplierType.valueOf(entity.supplierType()),
        entity.taxNo(),
        bankAccount,
        SupplierStatus.valueOf(entity.status()),
        entity.version(),
        entity.createdAt(),
        entity.updatedAt());
  }

  public static PayableEntity toEntity(Payable payable, Instant createdAt, Instant updatedAt) {
    Objects.requireNonNull(payable, "payable must not be null");
    Objects.requireNonNull(createdAt, "createdAt must not be null");
    Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    return new PayableEntity(
        payable.id(),
        payable.tenantId(),
        payable.payableNo(),
        payable.supplierId(),
        payable.sourceType(),
        payable.sourceId(),
        payable.originalAmount().currency(),
        payable.originalAmount().amount(),
        payable.adjustmentAmount().amount(),
        payable.payableAmount().amount(),
        payable.paidAmount().amount(),
        payable.outstandingAmount().amount(),
        payable.dueDate(),
        payable.status().name(),
        payable.version(),
        createdAt,
        updatedAt);
  }

  public static PaymentRequestEntity toEntity(
      PaymentRequest request, String workflowInstanceId, Instant createdAt, Instant updatedAt) {
    Objects.requireNonNull(request, "request must not be null");
    Objects.requireNonNull(createdAt, "createdAt must not be null");
    Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    return new PaymentRequestEntity(
        request.id(),
        request.tenantId(),
        request.requestNo(),
        request.supplierId(),
        request.currency(),
        request.requestedAmount().amount(),
        request.status().name(),
        workflowInstanceId,
        request.version(),
        createdAt,
        updatedAt);
  }

  public static PaymentRequestItemEntity toEntity(
      long id, long tenantId, long paymentRequestId, PaymentRequestItem item) {
    Objects.requireNonNull(item, "item must not be null");
    return new PaymentRequestItemEntity(
        id, tenantId, paymentRequestId, item.payableId(), item.amount().amount());
  }

  public static PayoutOrderEntity toEntity(PayoutOrder order) {
    Objects.requireNonNull(order, "order must not be null");
    return new PayoutOrderEntity(
        order.payoutNo(),
        order.requestId(),
        order.channel(),
        order.providerRequestNo(),
        order.providerStatus(),
        order.amount().amount(),
        order.amount().currency(),
        order.status().name(),
        order.unknownSince(),
        order.lastQueryAt(),
        order.queryCount(),
        order.version(),
        order.reservationHeld(),
        order.lateSuccess());
  }
}
