package com.company.alop.agreement.application.handler;

import com.company.alop.agreement.application.command.ResourceTransferCommands;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.event.ResourceTransferCompletedEvent;
import com.company.alop.agreement.domain.event.ResourceTransferFailedEvent;
import com.company.alop.agreement.domain.event.ResourceTransferRequestedEvent;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.policy.ResourceTransferPolicy;
import com.company.alop.agreement.domain.repository.AgreementRepository;
import com.company.alop.agreement.domain.repository.ResourceTransferRepository;
import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.util.List;
import java.util.Objects;

/** Orchestrates resource transfer commands (create, quote, workflow, execution, completion). */
public class ResourceTransferCommandHandler {

  private final AgreementRepository agreementRepository;
  private final ResourceTransferRepository transferRepository;
  private final AgreementEventPublisher eventPublisher;
  private final AgreementTransactionPort transactionPort;
  private final ResourceTransferPolicy policy = new ResourceTransferPolicy();

  public ResourceTransferCommandHandler(
      AgreementRepository agreementRepository,
      ResourceTransferRepository transferRepository,
      AgreementEventPublisher eventPublisher,
      AgreementTransactionPort transactionPort) {
    this.agreementRepository = Objects.requireNonNull(agreementRepository, "agreementRepository must not be null");
    this.transferRepository = Objects.requireNonNull(transferRepository, "transferRepository must not be null");
    this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    this.transactionPort = Objects.requireNonNull(transactionPort, "transactionPort must not be null");
  }

  public ResourceTransfer create(ResourceTransferCommands.CreateResourceTransferCommand cmd) {
    return transactionPort.inTransaction(() -> {
      Agreement agreement = agreementRepository.findById(cmd.tenantId(), cmd.agreementId())
          .orElseThrow(() -> new BusinessException(AgreementErrors.AGREEMENT_NOT_FOUND));
      policy.ensureAgreementEligible(
          agreement, cmd.fromResourceUnitId(), cmd.toResourceUnitId(),
          cmd.targetTenantSafe(), cmd.targetConflictFree());
      ResourceTransfer transfer = ResourceTransfer.createDraft(
          cmd.transferId(), cmd.tenantId(), cmd.transferNo(), cmd.agreementId(), cmd.customerId(),
          cmd.fromResourceUnitId(), cmd.toResourceUnitId(), cmd.requestedEffectiveAt(),
          cmd.reasonType(), cmd.reason(), cmd.now());
      transferRepository.create(transfer);
      eventPublisher.publish(List.of(new ResourceTransferRequestedEvent(
          cmd.tenantId(), transfer.id(), transfer.version(), transfer.transferNo(),
          transfer.agreementId(), transfer.fromResourceUnitId(), transfer.toResourceUnitId(),
          transfer.requestedEffectiveAt(), transfer.reasonType(), cmd.now())));
      return transfer;
    });
  }

  public ResourceTransfer quote(ResourceTransferCommands.QuoteResourceTransferCommand cmd) {
    return transactionPort.inTransaction(() -> {
      ResourceTransfer transfer = load(cmd.tenantId(), cmd.transferId());
      requireVersion(transfer, cmd.expectedVersion());
      policy.validateQuote(transfer, cmd.priceDifference(), cmd.depositDifference());
      transfer.quote(cmd.priceDifference(), cmd.depositDifference(), cmd.now());
      save(transfer, cmd.expectedVersion());
      return transfer;
    });
  }

  public ResourceTransfer execute(ResourceTransferCommands.ResourceTransferActionCommand cmd) {
    return transactionPort.inTransaction(() -> {
      ResourceTransfer transfer = load(cmd.tenantId(), cmd.transferId());
      requireVersion(transfer, cmd.expectedVersion());
      switch (cmd.action()) {
        case HOLD_TARGET -> transfer.holdTarget(cmd.now());
        case REQUEST_APPROVAL -> transfer.requestApproval(cmd.now());
        case APPROVE -> transfer.approve(cmd.workflowInstanceId(), cmd.now());
        case START_SIGNATURE -> transfer.startSignature(cmd.now());
        case SCHEDULE -> transfer.schedule(cmd.actualEffectiveAt(), cmd.now());
        case START_EXECUTION -> transfer.startExecution(cmd.now());
        case COMPLETE -> {
          transfer.complete(cmd.actualEffectiveAt(), cmd.now());
          save(transfer, cmd.expectedVersion());
          eventPublisher.publish(List.of(new ResourceTransferCompletedEvent(
              transfer.tenantId(), transfer.id(), transfer.version(), transfer.agreementId(),
              transfer.fromResourceUnitId(), transfer.toResourceUnitId(), cmd.now())));
          return transfer;
        }
        case CANCEL -> transfer.cancel(cmd.now());
        case FAIL -> {
          transfer.fail(cmd.now());
          save(transfer, cmd.expectedVersion());
          eventPublisher.publish(List.of(new ResourceTransferFailedEvent(
              transfer.tenantId(), transfer.id(), transfer.version(), transfer.transferNo(),
              transfer.agreementId(), "EXECUTION", "RESOURCE_TRANSFER_FAILED", false, cmd.now())));
          return transfer;
        }
        default -> throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE);
      }
      save(transfer, cmd.expectedVersion());
      return transfer;
    });
  }

  private ResourceTransfer load(long tenantId, long transferId) {
    return transferRepository.findById(tenantId, transferId)
        .orElseThrow(() -> new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE));
  }

  private static void requireVersion(ResourceTransfer transfer, int expectedVersion) {
    if (transfer.version() != expectedVersion) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }

  private void save(ResourceTransfer transfer, int expectedVersion) {
    if (!transferRepository.save(transfer, expectedVersion)) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
  }
}
