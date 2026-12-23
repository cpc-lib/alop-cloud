package com.company.alop.finance.infrastructure.persistence.converter;

import com.company.alop.finance.api.enums.CollectionStatus;
import com.company.alop.finance.api.enums.ReceivableStatus;
import com.company.alop.finance.api.enums.ReconciliationStatus;
import com.company.alop.finance.api.enums.RefundReservationStatus;
import com.company.alop.finance.api.enums.SecurityDepositStatus;
import com.company.alop.finance.api.enums.UnidentifiedCollectionStatus;
import com.company.alop.finance.domain.collection.CollectionRecord;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.finance.domain.reconciliation.ReconciliationBatch;
import com.company.alop.finance.domain.refundreservation.RefundAmountReservation;
import com.company.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import com.company.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;
import com.company.alop.finance.infrastructure.persistence.entity.CollectionRecordEntity;
import com.company.alop.finance.infrastructure.persistence.entity.ReceivableEntity;
import com.company.alop.finance.infrastructure.persistence.entity.ReconciliationBatchEntity;
import com.company.alop.finance.infrastructure.persistence.entity.RefundAmountReservationEntity;
import com.company.alop.finance.infrastructure.persistence.entity.SecurityDepositAccountEntity;
import com.company.alop.finance.infrastructure.persistence.entity.UnidentifiedCollectionEntity;

public final class FinanceConverter {

  private FinanceConverter() {}

  public static ReceivableEntity toEntity(Receivable r) {
    ReceivableEntity e = new ReceivableEntity();
    e.id = r.id; e.tenantId = r.tenantId; e.receivableNo = r.receivableNo;
    e.customerId = r.customerId; e.agreementId = r.agreementId; e.billId = r.billId;
    e.chargeType = r.chargeType; e.dueDate = r.dueDate; e.originalAmount = r.originalAmount;
    e.adjustmentAmount = r.adjustmentAmount; e.receivableAmount = r.receivableAmount;
    e.allocatedAmount = r.allocatedAmount; e.outstandingAmount = r.outstandingAmount;
    e.status = r.status.name(); e.version = r.version; e.createdAt = r.createdAt; e.updatedAt = r.updatedAt;
    return e;
  }

  public static Receivable toDomain(ReceivableEntity e) {
    return Receivable.rehydrate(e.id, e.tenantId, e.receivableNo, e.customerId, e.agreementId,
        e.billId, e.chargeType, e.dueDate, e.originalAmount, e.adjustmentAmount, e.receivableAmount,
        e.allocatedAmount, e.outstandingAmount, ReceivableStatus.valueOf(e.status), e.version,
        e.createdAt, e.updatedAt);
  }

  public static CollectionRecordEntity toEntity(CollectionRecord c) {
    CollectionRecordEntity e = new CollectionRecordEntity();
    e.id = c.id; e.tenantId = c.tenantId; e.collectionNo = c.collectionNo;
    e.customerId = c.customerId; e.collectionType = c.collectionType; e.sourceType = c.sourceType;
    e.sourceId = c.sourceId; e.currency = c.currency; e.amount = c.amount;
    e.allocatedAmount = c.allocatedAmount; e.unallocatedAmount = c.unallocatedAmount;
    e.collectionDate = c.collectionDate; e.status = c.status.name(); e.version = c.version;
    return e;
  }

  public static CollectionRecord toDomain(CollectionRecordEntity e) {
    return CollectionRecord.rehydrate(e.id, e.tenantId, e.collectionNo, e.customerId,
        e.collectionType, e.sourceType, e.sourceId, e.currency, e.amount, e.allocatedAmount,
        e.unallocatedAmount, e.collectionDate, CollectionStatus.valueOf(e.status), e.version);
  }

  public static SecurityDepositAccountEntity toEntity(SecurityDepositAccount a) {
    SecurityDepositAccountEntity e = new SecurityDepositAccountEntity();
    e.id = a.id; e.tenantId = a.tenantId; e.agreementId = a.agreementId; e.customerId = a.customerId;
    e.currency = a.currency; e.requiredAmount = a.requiredAmount; e.receivedAmount = a.receivedAmount;
    e.deductedAmount = a.deductedAmount; e.refundedAmount = a.refundedAmount;
    e.reservedRefundAmount = a.reservedRefundAmount; e.availableBalance = a.availableBalance;
    e.status = a.status.name(); e.version = a.version;
    return e;
  }

  public static SecurityDepositAccount toDomain(SecurityDepositAccountEntity e) {
    return SecurityDepositAccount.rehydrate(e.id, e.tenantId, e.agreementId, e.customerId,
        e.currency, e.requiredAmount, e.receivedAmount, e.deductedAmount, e.refundedAmount,
        e.reservedRefundAmount, e.availableBalance, SecurityDepositStatus.valueOf(e.status), e.version);
  }

  public static UnidentifiedCollectionEntity toEntity(UnidentifiedCollection u) {
    UnidentifiedCollectionEntity e = new UnidentifiedCollectionEntity();
    e.id = u.id; e.tenantId = u.tenantId; e.sourceType = u.sourceType; e.sourceId = u.sourceId;
    e.payerNameRaw = u.payerNameRaw; e.currency = u.currency; e.amount = u.amount;
    e.receivedAt = u.receivedAt; e.status = u.status.name();
    e.claimedCustomerId = u.claimedCustomerId; e.claimedAgreementId = u.claimedAgreementId;
    e.resultingCollectionId = u.resultingCollectionId; e.claimedBy = u.claimedBy;
    e.claimedAt = u.claimedAt; e.claimReason = u.claimReason; e.version = u.version;
    return e;
  }

  public static UnidentifiedCollection toDomain(UnidentifiedCollectionEntity e) {
    return UnidentifiedCollection.rehydrate(e.id, e.tenantId, e.sourceType, e.sourceId,
        e.payerNameRaw, e.currency, e.amount, e.receivedAt,
        UnidentifiedCollectionStatus.valueOf(e.status), e.claimedCustomerId, e.claimedAgreementId,
        e.resultingCollectionId, e.claimedBy, e.claimedAt, e.claimReason, e.version);
  }

  public static RefundAmountReservationEntity toEntity(RefundAmountReservation r) {
    RefundAmountReservationEntity e = new RefundAmountReservationEntity();
    e.id = r.id; e.tenantId = r.tenantId; e.reservationNo = r.reservationNo;
    e.refundRequestId = r.refundRequestId; e.paymentOrderId = r.paymentOrderId;
    e.originalPaymentTransactionId = r.originalPaymentTransactionId; e.customerId = r.customerId;
    e.currency = r.currency; e.requestedAmount = r.requestedAmount; e.reservedAmount = r.reservedAmount;
    e.confirmedAmount = r.confirmedAmount; e.status = r.status.name(); e.expireAt = r.expireAt;
    e.version = r.version;
    return e;
  }

  public static RefundAmountReservation toDomain(
      RefundAmountReservationEntity e, java.util.List<com.company.alop.finance.domain.refundreservation.RefundReservationTarget> targets) {
    return RefundAmountReservation.rehydrate(e.id, e.tenantId, e.reservationNo, e.refundRequestId,
        e.paymentOrderId, e.originalPaymentTransactionId, e.customerId, e.currency,
        e.requestedAmount, e.reservedAmount, e.confirmedAmount,
        RefundReservationStatus.valueOf(e.status), e.expireAt, e.version, targets);
  }

  public static ReconciliationBatchEntity toEntity(ReconciliationBatch b) {
    ReconciliationBatchEntity e = new ReconciliationBatchEntity();
    e.id = b.id; e.tenantId = b.tenantId; e.batchNo = b.batchNo; e.channel = b.channel;
    e.statementDate = b.statementDate; e.status = b.status.name();
    e.totalChannelCount = b.totalChannelCount; e.totalLocalCount = b.totalLocalCount;
    e.matchedCount = b.matchedCount; e.exceptionCount = b.exceptionCount;
    e.startedAt = b.startedAt; e.finishedAt = b.finishedAt;
    return e;
  }

  public static ReconciliationBatch toDomain(ReconciliationBatchEntity e) {
    ReconciliationBatch b = ReconciliationBatch.start(e.id, e.tenantId, e.batchNo, e.channel,
        e.statementDate, e.startedAt);
    b.status = ReconciliationStatus.valueOf(e.status);
    b.totalChannelCount = e.totalChannelCount;
    b.totalLocalCount = e.totalLocalCount;
    b.matchedCount = e.matchedCount;
    b.exceptionCount = e.exceptionCount;
    b.finishedAt = e.finishedAt;
    return b;
  }
}
