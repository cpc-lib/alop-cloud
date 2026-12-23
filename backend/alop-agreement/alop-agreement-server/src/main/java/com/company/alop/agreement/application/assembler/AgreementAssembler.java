package com.company.alop.agreement.application.assembler;

import com.company.alop.agreement.api.dto.AgreementClosureReadinessDto;
import com.company.alop.agreement.api.dto.AgreementPartyDto;
import com.company.alop.agreement.api.dto.AgreementView;
import com.company.alop.agreement.api.dto.HandoverDto;
import com.company.alop.agreement.api.dto.ResourceTransferDto;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import java.util.List;

/** Pure mapping between domain aggregates and published API DTOs. */
public final class AgreementAssembler {

  private AgreementAssembler() {}

  public static AgreementView toView(Agreement agreement) {
    return new AgreementView(
        agreement.id(), agreement.tenantId(), agreement.agreementNo(), agreement.agreementType(),
        agreement.customerId(), agreement.sourceQuotationVersionId(),
        agreement.sourceReservationId(), agreement.previousAgreementId(), agreement.signTime(),
        agreement.startTime(), agreement.endTime(), agreement.currency(), agreement.totalAmount(),
        agreement.depositAmount(), agreement.status(), agreement.expiryStage(),
        agreement.workflowInstanceId(), agreement.version(), agreement.createdAt(),
        agreement.updatedAt());
  }

  public static AgreementPartyDto toDto(AgreementParty party) {
    return new AgreementPartyDto(
        party.id(), party.tenantId(), party.agreementId(), party.partyRole(), party.partyType(),
        party.customerId(), party.organizationId(), party.externalPartyRef(),
        party.legalNameSnapshot(), party.unifiedCreditCodeSnapshot(),
        party.idNumberMaskedSnapshot(), party.contactNameSnapshot(), party.phoneMaskedSnapshot(),
        party.emailMaskedSnapshot(), party.addressSnapshot(), party.bankNameSnapshot(),
        party.bankAccountMaskedSnapshot(), party.taxNoSnapshot(), party.effectiveFrom(),
        party.effectiveTo(), party.status(), party.sourceType(), party.sourceId(),
        party.version());
  }

  public static ResourceTransferDto toDto(ResourceTransfer transfer) {
    return new ResourceTransferDto(
        transfer.id(), transfer.tenantId(), transfer.transferNo(), transfer.agreementId(),
        transfer.customerId(), transfer.fromResourceUnitId(), transfer.toResourceUnitId(),
        transfer.requestedEffectiveAt(), transfer.actualEffectiveAt(), transfer.reasonType(),
        transfer.reason(), transfer.priceDifference(), transfer.depositDifference(),
        transfer.billingImpactStatus(), transfer.status(), transfer.workflowInstanceId(),
        transfer.version());
  }

  public static HandoverDto toDto(HandoverOrder order) {
    List<HandoverDto.HandoverItemDto> items = order.items().stream()
        .map(i -> new HandoverDto.HandoverItemDto(
            i.id(), i.itemType(), i.itemName(), i.beforeValue(), i.afterValue(), i.amount(),
            i.evidenceFileId()))
        .toList();
    return new HandoverDto(
        order.id(), order.tenantId(), order.handoverNo(), order.agreementId(),
        order.handoverType(), order.plannedAt(), order.completedAt(), order.status().name(),
        order.signedFileId(), items);
  }

  public static AgreementClosureReadinessDto toReadiness(
      long agreementId, AgreementClosureFacts facts) {
    List<String> blockers = facts == null ? List.of("UNKNOWN") : facts.blockers();
    return new AgreementClosureReadinessDto(agreementId, blockers.isEmpty(), blockers);
  }
}
