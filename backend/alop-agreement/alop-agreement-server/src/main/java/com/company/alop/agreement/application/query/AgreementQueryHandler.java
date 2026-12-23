package com.company.alop.agreement.application.query;

import com.company.alop.agreement.api.dto.AgreementPartyDto;
import com.company.alop.agreement.api.dto.AgreementView;
import com.company.alop.agreement.api.dto.HandoverDto;
import com.company.alop.agreement.application.assembler.AgreementAssembler;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import com.company.alop.agreement.domain.repository.AgreementPartyRepository;
import com.company.alop.agreement.domain.repository.AgreementRepository;
import com.company.alop.agreement.domain.repository.HandoverRepository;
import com.company.alop.agreement.domain.repository.ResourceTransferRepository;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Read-side query handler backed by tenant-scoped domain repositories. */
public class AgreementQueryHandler {

  private final AgreementRepository agreementRepository;
  private final AgreementPartyRepository partyRepository;
  private final ResourceTransferRepository transferRepository;
  private final HandoverRepository handoverRepository;

  public AgreementQueryHandler(
      AgreementRepository agreementRepository,
      AgreementPartyRepository partyRepository,
      ResourceTransferRepository transferRepository,
      HandoverRepository handoverRepository) {
    this.agreementRepository = Objects.requireNonNull(agreementRepository, "agreementRepository must not be null");
    this.partyRepository = Objects.requireNonNull(partyRepository, "partyRepository must not be null");
    this.transferRepository = Objects.requireNonNull(transferRepository, "transferRepository must not be null");
    this.handoverRepository = Objects.requireNonNull(handoverRepository, "handoverRepository must not be null");
  }

  public AgreementView getAgreement(AgreementQueries.GetAgreementQuery query) {
    return AgreementAssembler.toView(load(query.tenantId(), query.agreementId()));
  }

  public List<AgreementView> listCustomerAgreements(AgreementQueries.ListCustomerAgreementsQuery query) {
    return agreementRepository.listByCustomer(query.tenantId(), query.customerId()).stream()
        .map(AgreementAssembler::toView)
        .toList();
  }

  public List<AgreementPartyDto> listParties(AgreementQueries.ListAgreementPartiesQuery query) {
    load(query.tenantId(), query.agreementId());
    return partyRepository.listByAgreement(
            query.tenantId(), query.agreementId(), query.includeRemoved()).stream()
        .map(AgreementAssembler::toDto)
        .toList();
  }

  public AgreementQueries.Agreement360View agreement360(AgreementQueries.Agreement360Query query) {
    Agreement agreement = load(query.tenantId(), query.agreementId());
    List<AgreementQueries.ResourceTransferView> transfers =
        transferRepository.listByAgreement(query.tenantId(), query.agreementId()).stream()
            .map(AgreementQueryHandler::transferView)
            .toList();
    List<AgreementQueries.HandoverView> handovers =
        handoverRepository.listByAgreement(query.tenantId(), query.agreementId()).stream()
            .map(AgreementQueryHandler::handoverView)
            .toList();
    return new AgreementQueries.Agreement360View(
        AgreementAssembler.toView(agreement), transfers, handovers);
  }

  public List<AgreementView> listExpiringAgreements(AgreementQueries.ListExpiringAgreementsQuery query) {
    return agreementRepository.listByTenant(query.tenantId()).stream()
        .filter(a -> !a.endTime().isBefore(query.fromInclusive())
            && a.endTime().isBefore(query.toExclusive()))
        .sorted(Comparator.comparing(Agreement::endTime))
        .map(AgreementAssembler::toView)
        .toList();
  }

  public HandoverDto getHandover(AgreementQueries.HandoverQuery query) {
    HandoverOrder order = handoverRepository.findById(query.tenantId(), query.handoverId())
        .orElseThrow(() -> new BusinessException(AgreementErrors.AGREEMENT_HANDOVER_INVALID));
    return AgreementAssembler.toDto(order);
  }

  public List<AgreementQueries.ResourceTransferView> listResourceTransfers(
      AgreementQueries.ResourceTransferQuery query) {
    return transferRepository.listByAgreement(query.tenantId(), query.agreementId()).stream()
        .map(AgreementQueryHandler::transferView)
        .toList();
  }

  public List<AgreementPartyDto> activeLessees(long tenantId, long agreementId, Instant at) {
    return partyRepository.listByAgreement(tenantId, agreementId, false).stream()
        .filter(p -> p.partyRole() == com.company.alop.agreement.api.enums.PartyRole.LESSEE)
        .filter(p -> p.activeAt(at))
        .map(AgreementAssembler::toDto)
        .toList();
  }

  private Agreement load(long tenantId, long agreementId) {
    return agreementRepository.findById(tenantId, agreementId)
        .orElseThrow(() -> new BusinessException(AgreementErrors.AGREEMENT_NOT_FOUND));
  }

  private static AgreementQueries.ResourceTransferView transferView(ResourceTransfer t) {
    return new AgreementQueries.ResourceTransferView(
        t.id(), t.transferNo(), t.agreementId(), t.fromResourceUnitId(), t.toResourceUnitId(),
        t.requestedEffectiveAt(), t.status().name(), t.version());
  }

  private static AgreementQueries.HandoverView handoverView(HandoverOrder h) {
    return new AgreementQueries.HandoverView(
        h.id(), h.handoverNo(), h.agreementId(), h.handoverType(), h.status().name());
  }
}
