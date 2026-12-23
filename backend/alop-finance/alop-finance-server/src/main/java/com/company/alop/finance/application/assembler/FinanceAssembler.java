package com.company.alop.finance.application.assembler;

import com.company.alop.finance.api.dto.AllocationDto;
import com.company.alop.finance.api.dto.CollectionDto;
import com.company.alop.finance.api.dto.ReceivableDto;
import com.company.alop.finance.api.dto.RefundReservationDto;
import com.company.alop.finance.api.dto.SecurityDepositDto;
import com.company.alop.finance.api.dto.UnidentifiedCollectionDto;
import com.company.alop.finance.domain.allocation.PaymentAllocation;
import com.company.alop.finance.domain.collection.CollectionRecord;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.finance.domain.refundreservation.RefundAmountReservation;
import com.company.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import com.company.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;

public final class FinanceAssembler {

  private FinanceAssembler() {}

  public static ReceivableDto toDto(Receivable r) {
    return new ReceivableDto(r.id, r.tenantId, r.receivableNo, r.customerId, r.agreementId,
        r.billId, r.chargeType, r.dueDate, r.receivableAmount, r.allocatedAmount,
        r.outstandingAmount, r.status, r.version);
  }

  public static CollectionDto toDto(CollectionRecord c) {
    return new CollectionDto(c.id, c.tenantId, c.collectionNo, c.customerId, c.sourceType,
        c.sourceId, c.currency, c.amount, c.allocatedAmount, c.unallocatedAmount, c.status, c.version);
  }

  public static AllocationDto toDto(PaymentAllocation a) {
    return new AllocationDto(a.id, a.tenantId, a.collectionId, a.receivableId, a.allocationAmount,
        a.allocationType, a.operatorId == null ? 0L : a.operatorId, a.allocatedAt, a.status.name());
  }

  public static RefundReservationDto toDto(RefundAmountReservation r) {
    return new RefundReservationDto(r.id, r.tenantId, r.reservationNo, r.refundRequestId,
        r.paymentOrderId, r.originalPaymentTransactionId, r.customerId, r.currency,
        r.requestedAmount, r.reservedAmount, r.confirmedAmount, r.status, r.version,
        r.targets.stream().map(t -> new RefundReservationDto.Target(
            t.targetType(), t.targetId(), t.reservedAmount())).toList());
  }

  public static SecurityDepositDto toDto(SecurityDepositAccount a) {
    return new SecurityDepositDto(a.id, a.tenantId, a.agreementId, a.customerId, a.currency,
        a.requiredAmount, a.receivedAmount, a.deductedAmount, a.refundedAmount,
        a.reservedRefundAmount, a.availableBalance, a.status, a.version);
  }

  public static UnidentifiedCollectionDto toDto(UnidentifiedCollection u) {
    return new UnidentifiedCollectionDto(u.id, u.tenantId, u.sourceType, u.sourceId,
        u.payerNameRaw, u.currency, u.amount, u.receivedAt, u.status, u.claimedCustomerId,
        u.claimedAgreementId, u.resultingCollectionId, u.version);
  }
}
