package com.company.alop.agreement.infrastructure.persistence.converter;

import com.company.alop.agreement.api.enums.AgreementChangeType;
import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import com.company.alop.agreement.api.enums.ResourceTransferStatus;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.change.AgreementChange;
import com.company.alop.agreement.domain.handover.HandoverItem;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import com.company.alop.agreement.domain.item.AgreementItem;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.domain.renewal.RenewalPriority;
import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import com.company.alop.agreement.domain.saga.AgreementSignSaga;
import com.company.alop.agreement.domain.saga.ResourceTransferSaga;
import com.company.alop.agreement.domain.signature.SignatureProcess;
import com.company.alop.agreement.domain.snapshot.AgreementSnapshot;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementChangeEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementItemEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementPartyEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementSignSagaEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementSnapshotEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.HandoverItemEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.HandoverOrderEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.RenewalPriorityEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.ResourceTransferEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.ResourceTransferSagaEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.SignatureProcessEntity;

/** Maps MyBatis entities <-> pure domain aggregates. */
public final class AgreementConverter {

  private AgreementConverter() {}

  public static AgreementEntity toEntity(Agreement a) {
    AgreementEntity e = new AgreementEntity();
    e.id = a.id();
    e.tenantId = a.tenantId();
    e.agreementNo = a.agreementNo();
    e.agreementType = a.agreementType().name();
    e.customerId = a.customerId();
    e.sourceQuotationVersionId = a.sourceQuotationVersionId();
    e.sourceReservationId = a.sourceReservationId();
    e.previousAgreementId = a.previousAgreementId();
    e.signTime = a.signTime();
    e.startTime = a.startTime();
    e.endTime = a.endTime();
    e.currency = a.currency();
    e.totalAmount = a.totalAmount();
    e.depositAmount = a.depositAmount();
    e.status = a.status().name();
    e.expiryStage = a.expiryStage();
    e.workflowInstanceId = a.workflowInstanceId();
    e.version = a.version();
    e.createdAt = a.createdAt();
    e.updatedAt = a.updatedAt();
    return e;
  }

  public static Agreement toDomain(AgreementEntity e) {
    return Agreement.rehydrate(
        e.id, e.tenantId, e.agreementNo, AgreementType.valueOf(e.agreementType), e.customerId,
        e.sourceQuotationVersionId, e.sourceReservationId, e.previousAgreementId, e.signTime,
        e.startTime, e.endTime, e.currency, e.totalAmount, e.depositAmount,
        AgreementStatus.valueOf(e.status), e.expiryStage, e.workflowInstanceId, e.version,
        e.createdAt, e.updatedAt);
  }

  public static AgreementItemEntity toEntity(AgreementItem i) {
    AgreementItemEntity e = new AgreementItemEntity();
    e.id = i.id();
    e.tenantId = i.tenantId();
    e.agreementId = i.agreementId();
    e.resourceUnitId = i.resourceUnitId();
    e.offeringId = i.offeringId();
    e.startTime = i.startTime();
    e.endTime = i.endTime();
    e.unitPrice = i.unitPrice();
    e.quantity = i.quantity();
    e.discountAmount = i.discountAmount();
    e.amount = i.amount();
    e.effectiveFrom = i.effectiveFrom();
    e.effectiveTo = i.effectiveTo();
    e.status = i.status();
    e.chargeableAreaSnapshot = i.chargeableAreaSnapshot();
    e.propertyFeeRate = i.propertyFeeRate();
    e.propertyFeePeriod = i.propertyFeePeriod();
    e.utilityMeterRefs = i.utilityMeterRefs();
    e.utilityTariffPolicyId = i.utilityTariffPolicyId();
    e.parkingProfileSnapshot = i.parkingProfileSnapshot();
    return e;
  }

  public static AgreementItem toDomain(AgreementItemEntity e) {
    return AgreementItem.rehydrate(
        e.id, e.tenantId, e.agreementId, e.resourceUnitId, e.offeringId, e.startTime, e.endTime,
        e.unitPrice, e.quantity, e.discountAmount, e.amount, e.effectiveFrom, e.effectiveTo,
        e.status, e.chargeableAreaSnapshot, e.propertyFeeRate, e.propertyFeePeriod,
        e.utilityMeterRefs, e.utilityTariffPolicyId, e.parkingProfileSnapshot);
  }

  public static AgreementPartyEntity toEntity(AgreementParty p) {
    AgreementPartyEntity e = new AgreementPartyEntity();
    e.id = p.id();
    e.tenantId = p.tenantId();
    e.agreementId = p.agreementId();
    e.partyRole = p.partyRole().name();
    e.partyType = p.partyType().name();
    e.customerId = p.customerId();
    e.organizationId = p.organizationId();
    e.externalPartyRef = p.externalPartyRef();
    e.legalNameSnapshot = p.legalNameSnapshot();
    e.unifiedCreditCodeSnapshot = p.unifiedCreditCodeSnapshot();
    e.idNumberMaskedSnapshot = p.idNumberMaskedSnapshot();
    e.contactNameSnapshot = p.contactNameSnapshot();
    e.phoneMaskedSnapshot = p.phoneMaskedSnapshot();
    e.emailMaskedSnapshot = p.emailMaskedSnapshot();
    e.addressSnapshot = p.addressSnapshot();
    e.bankNameSnapshot = p.bankNameSnapshot();
    e.bankAccountMaskedSnapshot = p.bankAccountMaskedSnapshot();
    e.taxNoSnapshot = p.taxNoSnapshot();
    e.effectiveFrom = p.effectiveFrom();
    e.effectiveTo = p.effectiveTo();
    e.status = p.status();
    e.sourceType = p.sourceType();
    e.sourceId = p.sourceId();
    e.version = p.version();
    return e;
  }

  public static AgreementParty toDomain(AgreementPartyEntity e) {
    return AgreementParty.rehydrate(
        e.id, e.tenantId, e.agreementId, PartyRole.valueOf(e.partyRole),
        PartyType.valueOf(e.partyType), e.customerId, e.organizationId, e.externalPartyRef,
        e.legalNameSnapshot, e.unifiedCreditCodeSnapshot, e.idNumberMaskedSnapshot,
        e.contactNameSnapshot, e.phoneMaskedSnapshot, e.emailMaskedSnapshot, e.addressSnapshot,
        e.bankNameSnapshot, e.bankAccountMaskedSnapshot, e.taxNoSnapshot, e.effectiveFrom,
        e.effectiveTo, e.status, e.sourceType, e.sourceId, e.version);
  }

  public static AgreementChangeEntity toEntity(AgreementChange c) {
    AgreementChangeEntity e = new AgreementChangeEntity();
    e.id = c.id();
    e.tenantId = c.tenantId();
    e.agreementId = c.agreementId();
    e.changeNo = c.changeNo();
    e.changeType = c.changeType().name();
    e.effectiveDate = c.effectiveDate();
    e.reason = c.reason();
    e.beforeSnapshot = c.beforeSnapshot();
    e.afterSnapshot = c.afterSnapshot();
    e.workflowInstanceId = c.workflowInstanceId();
    e.status = c.status().name();
    e.createdAt = c.createdAt();
    return e;
  }

  public static AgreementChange toDomain(AgreementChangeEntity e) {
    return AgreementChange.rehydrate(
        e.id, e.tenantId, e.agreementId, e.changeNo, AgreementChangeType.valueOf(e.changeType),
        e.effectiveDate, e.reason, e.beforeSnapshot, e.afterSnapshot, e.workflowInstanceId,
        AgreementChange.Status.valueOf(e.status), e.createdAt);
  }

  public static AgreementSnapshotEntity toEntity(AgreementSnapshot s) {
    AgreementSnapshotEntity e = new AgreementSnapshotEntity();
    e.id = s.id();
    e.tenantId = s.tenantId();
    e.agreementId = s.agreementId();
    e.snapshotVersion = s.snapshotVersion();
    e.snapshotType = s.snapshotType();
    e.payload = s.payloadJson();
    e.createdAt = s.createdAt();
    return e;
  }

  public static AgreementSnapshot toDomain(AgreementSnapshotEntity e) {
    return AgreementSnapshot.create(
        e.id, e.tenantId, e.agreementId, e.snapshotVersion, e.snapshotType, e.payload, e.createdAt);
  }

  public static SignatureProcessEntity toEntity(SignatureProcess p) {
    SignatureProcessEntity e = new SignatureProcessEntity();
    e.id = p.id();
    e.tenantId = p.tenantId();
    e.agreementId = p.agreementId();
    e.provider = p.provider();
    e.providerProcessNo = p.providerProcessNo();
    e.status = p.status().name();
    e.signedFileId = p.signedFileId();
    e.fileSha256 = p.fileSha256();
    e.createdAt = p.createdAt();
    e.updatedAt = p.updatedAt();
    return e;
  }

  public static SignatureProcess toDomain(SignatureProcessEntity e) {
    return SignatureProcess.rehydrate(
        e.id, e.tenantId, e.agreementId, e.provider, e.providerProcessNo,
        SignatureProcess.Status.valueOf(e.status), e.signedFileId, e.fileSha256,
        e.createdAt, e.updatedAt);
  }

  public static HandoverOrderEntity toEntity(HandoverOrder o) {
    HandoverOrderEntity e = new HandoverOrderEntity();
    e.id = o.id();
    e.tenantId = o.tenantId();
    e.handoverNo = o.handoverNo();
    e.agreementId = o.agreementId();
    e.handoverType = o.handoverType();
    e.plannedAt = o.plannedAt();
    e.completedAt = o.completedAt();
    e.status = o.status().name();
    e.signedFileId = o.signedFileId();
    return e;
  }

  public static HandoverOrder toDomain(HandoverOrderEntity e, java.util.List<HandoverItem> items) {
    return HandoverOrder.rehydrate(
        e.id, e.tenantId, e.handoverNo, e.agreementId, e.handoverType, e.plannedAt,
        e.completedAt, HandoverOrder.Status.valueOf(e.status), e.signedFileId, items);
  }

  public static HandoverItemEntity toEntity(HandoverItem i) {
    HandoverItemEntity e = new HandoverItemEntity();
    e.id = i.id();
    e.tenantId = i.tenantId();
    e.handoverOrderId = i.handoverOrderId();
    e.itemType = i.itemType();
    e.itemName = i.itemName();
    e.beforeValue = i.beforeValue();
    e.afterValue = i.afterValue();
    e.amount = i.amount();
    e.evidenceFileId = i.evidenceFileId();
    return e;
  }

  public static HandoverItem toDomain(HandoverItemEntity e) {
    return new HandoverItem(
        e.id, e.tenantId, e.handoverOrderId, e.itemType, e.itemName, e.beforeValue,
        e.afterValue, e.amount, e.evidenceFileId);
  }

  public static RenewalPriorityEntity toEntity(RenewalPriority p) {
    RenewalPriorityEntity e = new RenewalPriorityEntity();
    e.id = p.id();
    e.tenantId = p.tenantId();
    e.agreementId = p.agreementId();
    e.customerId = p.customerId();
    e.resourceUnitId = p.resourceUnitId();
    e.priorityStart = p.priorityStart();
    e.priorityEnd = p.priorityEnd();
    e.priorityMode = p.priorityMode();
    e.status = p.status().name();
    e.decisionAt = p.decisionAt();
    e.decisionBy = p.decisionBy();
    e.decisionReason = p.decisionReason();
    return e;
  }

  public static RenewalPriority toDomain(RenewalPriorityEntity e) {
    return RenewalPriority.rehydrate(
        e.id, e.tenantId, e.agreementId, e.customerId, e.resourceUnitId, e.priorityStart,
        e.priorityEnd, e.priorityMode, RenewalPriority.Status.valueOf(e.status), e.decisionAt,
        e.decisionBy, e.decisionReason);
  }

  public static ResourceTransferEntity toEntity(ResourceTransfer t) {
    ResourceTransferEntity e = new ResourceTransferEntity();
    e.id = t.id();
    e.tenantId = t.tenantId();
    e.transferNo = t.transferNo();
    e.agreementId = t.agreementId();
    e.customerId = t.customerId();
    e.fromResourceUnitId = t.fromResourceUnitId();
    e.toResourceUnitId = t.toResourceUnitId();
    e.requestedEffectiveAt = t.requestedEffectiveAt();
    e.actualEffectiveAt = t.actualEffectiveAt();
    e.reasonType = t.reasonType();
    e.reason = t.reason();
    e.priceDifference = t.priceDifference();
    e.depositDifference = t.depositDifference();
    e.billingImpactStatus = t.billingImpactStatus();
    e.status = t.status().name();
    e.workflowInstanceId = t.workflowInstanceId();
    e.version = t.version();
    e.createdAt = t.createdAt();
    return e;
  }

  public static ResourceTransfer toDomain(ResourceTransferEntity e) {
    return ResourceTransfer.rehydrate(
        e.id, e.tenantId, e.transferNo, e.agreementId, e.customerId, e.fromResourceUnitId,
        e.toResourceUnitId, e.requestedEffectiveAt, e.actualEffectiveAt, e.reasonType, e.reason,
        e.priceDifference, e.depositDifference, e.billingImpactStatus,
        ResourceTransferStatus.valueOf(e.status), e.workflowInstanceId, e.version, e.createdAt);
  }

  public static AgreementSignSagaEntity toEntity(AgreementSignSaga s) {
    AgreementSignSagaEntity e = new AgreementSignSagaEntity();
    e.id = s.id();
    e.tenantId = s.tenantId();
    e.agreementId = s.agreementId();
    e.reservationId = s.reservationId();
    e.processStatus = s.status().name();
    e.assetCommitStatus = s.status().name();
    e.agreementCommitStatus = s.status().name();
    e.retryCount = s.retryCount();
    e.lastError = s.lastError();
    e.requestId = s.requestId();
    e.updatedAt = s.updatedAt();
    return e;
  }

  public static AgreementSignSaga toDomain(AgreementSignSagaEntity e) {
    return AgreementSignSaga.rehydrate(
        e.id, e.tenantId, e.agreementId, e.reservationId, e.requestId,
        AgreementSignSaga.Status.valueOf(e.processStatus), e.retryCount, e.lastError, e.updatedAt);
  }

  public static ResourceTransferSagaEntity toEntity(ResourceTransferSaga s) {
    ResourceTransferSagaEntity e = new ResourceTransferSagaEntity();
    e.id = s.id();
    e.tenantId = s.tenantId();
    e.transferId = s.transferId();
    e.agreementId = s.agreementId();
    e.fromResourceUnitId = s.fromResourceUnitId();
    e.toResourceUnitId = s.toResourceUnitId();
    e.status = s.status().name();
    e.sourceReleased = s.sourceReleased();
    e.lastError = s.lastError();
    e.updatedAt = s.updatedAt();
    return e;
  }

  public static ResourceTransferSaga toDomain(ResourceTransferSagaEntity e) {
    return ResourceTransferSaga.rehydrate(
        e.id, e.tenantId, e.transferId, e.agreementId, e.fromResourceUnitId,
        e.toResourceUnitId, ResourceTransferSaga.Status.valueOf(e.status), e.sourceReleased,
        e.lastError, e.updatedAt);
  }
}
