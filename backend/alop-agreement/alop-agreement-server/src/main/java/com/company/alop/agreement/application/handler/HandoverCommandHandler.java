package com.company.alop.agreement.application.handler;

import com.company.alop.agreement.application.command.HandoverCommands;
import com.company.alop.agreement.domain.handover.HandoverItem;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.agreement.domain.repository.AgreementRepository;
import com.company.alop.agreement.domain.repository.HandoverRepository;
import com.company.alop.framework.common.error.BusinessException;
import java.util.Objects;

/** Handover command handler; completing a handover requires signed file + checklist items. */
public class HandoverCommandHandler {

  private final AgreementRepository agreementRepository;
  private final HandoverRepository handoverRepository;
  private final AgreementTransactionPort transactionPort;

  public HandoverCommandHandler(
      AgreementRepository agreementRepository,
      HandoverRepository handoverRepository,
      AgreementTransactionPort transactionPort) {
    this.agreementRepository = Objects.requireNonNull(agreementRepository, "agreementRepository must not be null");
    this.handoverRepository = Objects.requireNonNull(handoverRepository, "handoverRepository must not be null");
    this.transactionPort = Objects.requireNonNull(transactionPort, "transactionPort must not be null");
  }

  public HandoverOrder create(HandoverCommands.CreateHandoverCommand cmd) {
    return transactionPort.inTransaction(() -> {
      agreementRepository.findById(cmd.tenantId(), cmd.agreementId())
          .orElseThrow(() -> new BusinessException(AgreementErrors.AGREEMENT_NOT_FOUND));
      HandoverOrder order = HandoverOrder.create(
          cmd.handoverId(), cmd.tenantId(), cmd.handoverNo(), cmd.agreementId(),
          cmd.handoverType(), cmd.plannedAt());
      handoverRepository.create(order);
      return order;
    });
  }

  public HandoverOrder addItem(HandoverCommands.AddHandoverItemCommand cmd) {
    return transactionPort.inTransaction(() -> {
      HandoverOrder order = load(cmd.tenantId(), cmd.handoverOrderId());
      HandoverItem item = new HandoverItem(
          cmd.itemId(), cmd.tenantId(), cmd.handoverOrderId(), cmd.itemType(), cmd.itemName(),
          cmd.beforeValue(), cmd.afterValue(), cmd.amount(), cmd.evidenceFileId());
      order.addItem(item);
      handoverRepository.addItem(item);
      return order;
    });
  }

  public HandoverOrder complete(HandoverCommands.CompleteHandoverCommand cmd) {
    return transactionPort.inTransaction(() -> {
      HandoverOrder order = load(cmd.tenantId(), cmd.handoverOrderId());
      order.complete(cmd.signedFileId(), cmd.now());
      handoverRepository.save(order);
      return order;
    });
  }

  private HandoverOrder load(long tenantId, long handoverId) {
    return handoverRepository.findById(tenantId, handoverId)
        .orElseThrow(() -> new BusinessException(AgreementErrors.AGREEMENT_HANDOVER_INVALID));
  }
}
