package com.company.alop.agreement.application.handler;

import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import com.company.alop.agreement.application.command.AgreementCommands;
import com.company.alop.agreement.application.command.AgreementPartyCommands;
import com.company.alop.agreement.application.command.AgreementRenewalCommands;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.change.AgreementChange;
import com.company.alop.agreement.domain.event.AgreementClosedEvent;
import com.company.alop.agreement.domain.event.AgreementEffectiveEvent;
import com.company.alop.agreement.domain.event.AgreementPartyChangedEvent;
import com.company.alop.agreement.domain.event.AgreementSignedEvent;
import com.company.alop.agreement.domain.event.DomainEvent;
import com.company.alop.agreement.domain.event.RenewalPriorityCreatedEvent;
import com.company.alop.agreement.domain.item.AgreementItem;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.domain.policy.AgreementPartyPolicy;
import com.company.alop.agreement.domain.policy.SensitiveDataMasker;
import com.company.alop.agreement.domain.renewal.RenewalPriority;
import com.company.alop.agreement.domain.repository.AgreementChangeRepository;
import com.company.alop.agreement.domain.repository.AgreementItemRepository;
import com.company.alop.agreement.domain.repository.AgreementPartyRepository;
import com.company.alop.agreement.domain.repository.AgreementRepository;
import com.company.alop.agreement.domain.repository.RenewalPriorityRepository;
import com.company.alop.agreement.domain.repository.SignatureProcessRepository;
import com.company.alop.agreement.domain.service.AgreementDomainService;
import com.company.alop.agreement.domain.signature.SignatureProcess;
import com.company.alop.agreement.domain.termination.AgreementTermination;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/** Orchestrates agreement lifecycle, party, change and renewal commands with optimistic CAS. */
public class AgreementCommandHandler {

  private final AgreementRepository agreementRepository;
  private final AgreementItemRepository itemRepository;
  private final AgreementPartyRepository partyRepository;
  private final AgreementChangeRepository changeRepository;
  private final SignatureProcessRepository signatureProcessRepository;
  private final RenewalPriorityRepository renewalPriorityRepository;
  private final AgreementEventPublisher eventPublisher;
  private final AgreementTransactionPort transactionPort;
  private final LongSupplier idGenerator;
  private final AgreementDomainService domainService = new AgreementDomainService();
  private final AgreementPartyPolicy partyPolicy = new AgreementPartyPolicy();

  public AgreementCommandHandler(
      AgreementRepository agreementRepository,
      AgreementItemRepository itemRepository,
      AgreementPartyRepository partyRepository,
      AgreementChangeRepository changeRepository,
      SignatureProcessRepository signatureProcessRepository,
      RenewalPriorityRepository renewalPriorityRepository,
      AgreementEventPublisher eventPublisher,
      AgreementTransactionPort transactionPort,
      LongSupplier idGenerator) {
    this.agreementRepository = Objects.requireNonNull(agreementRepository, "agreementRepository must not be null");
    this.itemRepository = Objects.requireNonNull(itemRepository, "itemRepository must not be null");
    this.partyRepository = Objects.requireNonNull(partyRepository, "partyRepository must not be null");
    this.changeRepository = Objects.requireNonNull(changeRepository, "changeRepository must not be null");
    this.signatureProcessRepository = Objects.requireNonNull(signatureProcessRepository, "signatureProcessRepository must not be null");
    this.renewalPriorityRepository = Objects.requireNonNull(renewalPriorityRepository, "renewalPriorityRepository must not be null");
    this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    this.transactionPort = Objects.requireNonNull(transactionPort, "transactionPort must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
  }

  public Agreement createDraft(AgreementCommands.CreateAgreementCommand cmd) {
    Agreement agreement = domainService.createDraft(
        idGenerator.getAsLong(), cmd.tenantId(), cmd.agreementNo(), cmd.agreementType(),
        cmd.customerId(), cmd.sourceQuotationVersionId(), cmd.sourceReservationId(),
        cmd.previousAgreementId(), cmd.startTime(), cmd.endTime(), cmd.currency(),
        cmd.totalAmount(), cmd.depositAmount(), cmd.now());
    return transactionPort.inTransaction(() -> {
      agreementRepository.create(agreement);
      return agreement;
    });
  }

  public Agreement submit(AgreementCommands.SubmitAgreementCommand cmd) {
    return mutate(cmd.tenantId(), cmd.agreementId(), cmd.expectedVersion(), cmd.now(),
        (agreement, now) -> agreement.submit(now), List.of());
  }

  public Agreement approve(AgreementCommands.ApproveAgreementCommand cmd) {
    return mutate(cmd.tenantId(), cmd.agreementId(), cmd.expectedVersion(), cmd.now(),
        (agreement, now) -> agreement.approve(now), List.of());
  }

  public Agreement reject(AgreementCommands.RejectAgreementCommand cmd) {
    return mutate(cmd.tenantId(), cmd.agreementId(), cmd.expectedVersion(), cmd.now(),
        (agreement, now) -> agreement.reject(now), List.of());
  }

  public Agreement startSignature(AgreementCommands.StartSignatureCommand cmd) {
    return mutate(cmd.tenantId(), cmd.agreementId(), cmd.expectedVersion(), cmd.now(),
        (agreement, now) -> agreement.startSignature(now), List.of());
  }

  public Agreement sign(AgreementCommands.SignAgreementCommand cmd) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = load(cmd.tenantId(), cmd.agreementId());
      requireVersion(agreement, cmd.expectedVersion());
      SignatureProcess process = signatureProcessRepository
          .findByAgreementId(cmd.tenantId(), cmd.agreementId())
          .orElseGet(() -> {
            SignatureProcess created = SignatureProcess.create(
                idGenerator.getAsLong(), cmd.tenantId(), cmd.agreementId(), cmd.provider(),
                cmd.signMethod() == null ? "ELECTRONIC" : cmd.signMethod(), cmd.now());
            signatureProcessRepository.create(created);
            return created;
          });
      if (process.status() == SignatureProcess.Status.INITIATED) {
        process.start("SIG-" + process.id(), cmd.now());
      }
      if (process.status() != SignatureProcess.Status.SIGNED) {
        if (cmd.signedFileId() == null || cmd.fileSha256() == null) {
          throw new BusinessException(AgreementErrors.AGREEMENT_SIGNATURE_INVALID);
        }
        process.markSigned(cmd.signedFileId(), cmd.fileSha256(), cmd.now());
        signatureProcessRepository.save(process);
      }
      domainService.sign(agreement, process, cmd.now());
      save(agreement, cmd.expectedVersion());
      List<AgreementItem> items = itemRepository.listByAgreement(cmd.tenantId(), cmd.agreementId());
      List<AgreementSignedEvent.Item> eventItems = items.stream()
          .map(i -> new AgreementSignedEvent.Item(
              i.resourceUnitId(), i.offeringId(), i.startTime(), i.endTime()))
          .toList();
      eventPublisher.publish(List.of(new AgreementSignedEvent(
          agreement.tenantId(), agreement.id(), agreement.version(), agreement.agreementNo(),
          agreement.customerId(), agreement.agreementType().name(), agreement.startTime(),
          agreement.endTime(), agreement.currency(), agreement.totalAmount(), eventItems, cmd.now())));
      return agreement;
    });
  }

  public Agreement activate(AgreementCommands.ActivateAgreementCommand cmd) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = load(cmd.tenantId(), cmd.agreementId());
      requireVersion(agreement, cmd.expectedVersion());
      agreement.activate(cmd.now());
      save(agreement, cmd.expectedVersion());
      List<Long> units = itemRepository.listByAgreement(cmd.tenantId(), cmd.agreementId()).stream()
          .map(AgreementItem::resourceUnitId).toList();
      eventPublisher.publish(List.of(new AgreementEffectiveEvent(
          agreement.tenantId(), agreement.id(), agreement.version(), agreement.agreementNo(),
          agreement.customerId(), cmd.now(), agreement.endTime(), units, cmd.now())));
      return agreement;
    });
  }

  public Agreement markExpiring(AgreementCommands.MarkExpiringCommand cmd) {
    return mutate(cmd.tenantId(), cmd.agreementId(), cmd.expectedVersion(), cmd.now(),
        (agreement, now) -> agreement.markExpiring(now), List.of());
  }

  public Agreement expire(AgreementCommands.ExpireAgreementCommand cmd) {
    return mutate(cmd.tenantId(), cmd.agreementId(), cmd.expectedVersion(), cmd.now(),
        (agreement, now) -> agreement.expire(now), List.of());
  }

  public Agreement requestTermination(AgreementCommands.RequestTerminationCommand cmd) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = load(cmd.tenantId(), cmd.agreementId());
      requireVersion(agreement, cmd.expectedVersion());
      domainService.requestTermination(
          agreement, AgreementTermination.of(cmd.effectiveDate(), cmd.reason()), cmd.now());
      save(agreement, cmd.expectedVersion());
      return agreement;
    });
  }

  public Agreement terminate(AgreementCommands.TerminateAgreementCommand cmd) {
    return mutate(cmd.tenantId(), cmd.agreementId(), cmd.expectedVersion(), cmd.now(),
        (agreement, now) -> agreement.terminate(now), List.of());
  }

  public Agreement close(AgreementCommands.CloseAgreementCommand cmd) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = load(cmd.tenantId(), cmd.agreementId());
      requireVersion(agreement, cmd.expectedVersion());
      domainService.close(agreement, cmd.facts(), cmd.now());
      save(agreement, cmd.expectedVersion());
      String reason = cmd.reason() == null || cmd.reason().isBlank() ? "NORMAL_EXPIRY" : cmd.reason().trim();
      eventPublisher.publish(List.of(new AgreementClosedEvent(
          agreement.tenantId(), agreement.id(), agreement.version(), agreement.agreementNo(),
          agreement.customerId(), cmd.now(), reason, true)));
      return agreement;
    });
  }

  public AgreementParty addParty(AgreementPartyCommands.AddAgreementPartyCommand cmd) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = load(cmd.tenantId(), cmd.agreementId());
      partyPolicy.ensureMutableBeforeSigning(agreement);
      AgreementParty party = buildParty(
          idGenerator.getAsLong(), cmd.tenantId(), cmd.agreementId(), cmd.partyRole(),
          cmd.partyType(), cmd.customerId(), cmd.organizationId(), cmd.externalPartyRef(),
          cmd.legalNameSnapshot(), cmd.unifiedCreditCodeSnapshot(), cmd.idNumberRaw(),
          cmd.contactNameSnapshot(), cmd.phoneRaw(), cmd.emailRaw(), cmd.addressSnapshot(),
          cmd.bankNameSnapshot(), cmd.bankAccountRaw(), cmd.taxNoSnapshot(), cmd.effectiveFrom(),
          cmd.effectiveTo());
      List<AgreementParty> candidate = new ArrayList<>(
          partyRepository.listByAgreement(cmd.tenantId(), cmd.agreementId(), false));
      candidate.add(party);
      Instant at = cmd.effectiveFrom() == null ? cmd.now() : cmd.effectiveFrom();
      partyPolicy.validateDraft(agreement, candidate, at);
      partyPolicy.validateSnapshotFields(party);
      partyRepository.create(party);
      return party;
    });
  }

  public AgreementParty removeParty(AgreementPartyCommands.RemoveAgreementPartyCommand cmd) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = load(cmd.tenantId(), cmd.agreementId());
      partyPolicy.ensureMutableBeforeSigning(agreement);
      AgreementParty party = partyRepository.findById(cmd.tenantId(), cmd.partyId())
          .filter(p -> p.agreementId() == cmd.agreementId())
          .orElseThrow(() -> new BusinessException(AgreementErrors.AGREEMENT_PARTY_INVALID));
      if (party.version() != cmd.expectedVersion()) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      party.remove(cmd.now());
      List<AgreementParty> candidate = new ArrayList<>(
          partyRepository.listByAgreement(cmd.tenantId(), cmd.agreementId(), false));
      candidate.removeIf(p -> p.id() == party.id());
      candidate.add(party);
      partyPolicy.validateDraft(agreement, candidate, cmd.now());
      if (!partyRepository.update(party, cmd.expectedVersion())) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return party;
    });
  }

  /** Signed/effective party change: append effective row + AgreementChange(PARTY_CHANGE), keep history. */
  public AgreementChange changeParty(AgreementPartyCommands.ChangeAgreementPartyCommand cmd) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = load(cmd.tenantId(), cmd.agreementId());
      if (!agreement.isTimelineSignedOrLater()) {
        throw new BusinessException(AgreementErrors.AGREEMENT_PARTY_INVALID);
      }
      AgreementParty party = buildParty(
          idGenerator.getAsLong(), cmd.tenantId(), cmd.agreementId(), cmd.partyRole(),
          cmd.partyType(), cmd.customerId(), cmd.organizationId(), cmd.externalPartyRef(),
          cmd.legalNameSnapshot(), cmd.unifiedCreditCodeSnapshot(), cmd.idNumberRaw(),
          cmd.contactNameSnapshot(), cmd.phoneRaw(), cmd.emailRaw(), cmd.addressSnapshot(),
          cmd.bankNameSnapshot(), cmd.bankAccountRaw(), cmd.taxNoSnapshot(), cmd.effectiveDate(),
          null);
      partyPolicy.validateSnapshotFields(party);
      partyRepository.create(party);
      String before = "{\"partyRole\":\"" + cmd.partyRole() + "\"}";
      String after = "{\"partyRole\":\"" + cmd.partyRole() + "\",\"legalName\":\""
          + party.legalNameSnapshot().replace("\"", "\\\"") + "\",\"partyId\":" + party.id() + "}";
      AgreementChange change = AgreementChange.createDraft(
          cmd.changeId() <= 0 ? idGenerator.getAsLong() : cmd.changeId(), cmd.tenantId(),
          cmd.agreementId(), cmd.changeNo(), com.company.alop.agreement.api.enums.AgreementChangeType.PARTY_CHANGE,
          cmd.effectiveDate(), cmd.reason(), before, after, null, cmd.now());
      changeRepository.create(change);
      eventPublisher.publish(List.of(new AgreementPartyChangedEvent(
          cmd.tenantId(), cmd.agreementId(), agreement.version(), change.id(), cmd.now())));
      return change;
    });
  }

  public AgreementChange createChange(AgreementRenewalCommands.CreateAgreementChangeCommand cmd) {
    return transactionPort.inTransaction(() -> {
      load(cmd.tenantId(), cmd.agreementId());
      AgreementChange change = AgreementChange.createDraft(
          cmd.changeId() <= 0 ? idGenerator.getAsLong() : cmd.changeId(), cmd.tenantId(),
          cmd.agreementId(), cmd.changeNo(), cmd.changeType(), cmd.effectiveDate(), cmd.reason(),
          cmd.beforeSnapshot(), cmd.afterSnapshot(), cmd.workflowInstanceId(), cmd.now());
      changeRepository.create(change);
      return change;
    });
  }

  public RenewalPriority createRenewal(AgreementRenewalCommands.CreateRenewalCommand cmd) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = load(cmd.tenantId(), cmd.agreementId());
      long id = cmd.renewalPriorityId() <= 0 ? idGenerator.getAsLong() : cmd.renewalPriorityId();
      RenewalPriority priority = domainService.createRenewalPriority(
          id, agreement, cmd.resourceUnitId(), cmd.priorityStart(), cmd.priorityEnd(),
          cmd.priorityMode());
      renewalPriorityRepository.create(priority);
      eventPublisher.publish(List.of(new RenewalPriorityCreatedEvent(
          cmd.tenantId(), priority.id(), 0L, cmd.agreementId(), priority.customerId(),
          priority.priorityMode(), priority.priorityEnd(),
          "AGR:" + cmd.agreementId() + ":RENEWAL", cmd.now())));
      return priority;
    });
  }

  private Agreement mutate(
      long tenantId, long agreementId, int expectedVersion, Instant now,
      java.util.function.BiConsumer<Agreement, Instant> action, List<DomainEvent> events) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = load(tenantId, agreementId);
      requireVersion(agreement, expectedVersion);
      action.accept(agreement, now);
      save(agreement, expectedVersion);
      if (!events.isEmpty()) eventPublisher.publish(events);
      return agreement;
    });
  }

  private Agreement load(long tenantId, long agreementId) {
    return agreementRepository.findById(tenantId, agreementId)
        .orElseThrow(() -> new BusinessException(AgreementErrors.AGREEMENT_NOT_FOUND));
  }

  private static void requireVersion(Agreement agreement, int expectedVersion) {
    if (agreement.version() != expectedVersion) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }

  private void save(Agreement agreement, int expectedVersion) {
    if (!agreementRepository.save(agreement, expectedVersion)) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }

  private static AgreementParty buildParty(
      long id, long tenantId, long agreementId, PartyRole role, PartyType type, Long customerId,
      Long organizationId, String externalRef, String legalName, String unifiedCreditCode,
      String idNumberRaw, String contactName, String phoneRaw, String emailRaw, String address,
      String bankName, String bankAccountRaw, String taxNo, Instant effectiveFrom,
      Instant effectiveTo) {
    Instant from = effectiveFrom == null ? Instant.now() : effectiveFrom;
    return AgreementParty.create(
        id, tenantId, agreementId, role, type, customerId, organizationId, externalRef,
        legalName, unifiedCreditCode, SensitiveDataMasker.maskIdNumber(idNumberRaw), contactName,
        SensitiveDataMasker.maskPhone(phoneRaw), SensitiveDataMasker.maskEmail(emailRaw),
        address, bankName, SensitiveDataMasker.maskBankAccount(bankAccountRaw), taxNo, from,
        effectiveTo, "MANUAL", null);
  }
}
