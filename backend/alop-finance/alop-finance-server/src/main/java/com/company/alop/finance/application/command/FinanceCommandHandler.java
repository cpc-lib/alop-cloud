package com.company.alop.finance.application.command;

import com.company.alop.finance.api.dto.AllocationDto;
import com.company.alop.finance.api.dto.CollectionDto;
import com.company.alop.finance.api.dto.ReceivableDto;
import com.company.alop.finance.api.dto.RefundReservationDto;
import com.company.alop.finance.api.dto.SecurityDepositDto;
import com.company.alop.finance.api.dto.UnidentifiedCollectionDto;
import com.company.alop.finance.application.assembler.FinanceAssembler;
import com.company.alop.finance.domain.allocation.PaymentAllocation;
import com.company.alop.finance.domain.allocationreversal.AllocationReversal;
import com.company.alop.finance.domain.collection.CollectionRecord;
import com.company.alop.finance.domain.event.AllocationCreatedEvent;
import com.company.alop.finance.domain.event.AllocationReversedEvent;
import com.company.alop.finance.domain.event.CollectionCreatedEvent;
import com.company.alop.finance.domain.event.DomainEvent;
import com.company.alop.finance.domain.event.ReceivableCreatedEvent;
import com.company.alop.finance.domain.event.SecurityDepositSettledEvent;
import com.company.alop.finance.domain.event.UnidentifiedCollectionClaimedEvent;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.finance.domain.refundreservation.RefundAmountReservation;
import com.company.alop.finance.domain.refundreservation.RefundReservationTarget;
import com.company.alop.finance.domain.repository.AllocationRepository;
import com.company.alop.finance.domain.repository.CollectionRepository;
import com.company.alop.finance.domain.repository.ReceivableRepository;
import com.company.alop.finance.domain.repository.RefundReservationRepository;
import com.company.alop.finance.domain.repository.SecurityDepositRepository;
import com.company.alop.finance.domain.repository.UnidentifiedCollectionRepository;
import com.company.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import com.company.alop.finance.domain.service.FinanceDomainService;
import com.company.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;
import com.company.alop.finance.domain.writeoff.WriteOffRequest;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

public class FinanceCommandHandler {

  private final FinanceDomainService domainService;
  private final ReceivableRepository receivables;
  private final CollectionRepository collections;
  private final AllocationRepository allocations;
  private final RefundReservationRepository refundReservations;
  private final SecurityDepositRepository deposits;
  private final UnidentifiedCollectionRepository unidentifiedCollections;
  private final FinanceEventPublisher publisher;
  private final LongSupplier ids;
  private final Clock clock;

  public FinanceCommandHandler(
      FinanceDomainService domainService,
      ReceivableRepository receivables,
      CollectionRepository collections,
      AllocationRepository allocations,
      RefundReservationRepository refundReservations,
      SecurityDepositRepository deposits,
      UnidentifiedCollectionRepository unidentifiedCollections,
      FinanceEventPublisher publisher,
      LongSupplier ids,
      Clock clock) {
    this.domainService = Objects.requireNonNull(domainService, "domainService must not be null");
    this.receivables = Objects.requireNonNull(receivables, "receivables must not be null");
    this.collections = Objects.requireNonNull(collections, "collections must not be null");
    this.allocations = Objects.requireNonNull(allocations, "allocations must not be null");
    this.refundReservations = Objects.requireNonNull(refundReservations, "refundReservations must not be null");
    this.deposits = Objects.requireNonNull(deposits, "deposits must not be null");
    this.unidentifiedCollections = Objects.requireNonNull(unidentifiedCollections, "unidentifiedCollections must not be null");
    this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
    this.ids = Objects.requireNonNull(ids, "ids must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public ReceivableDto createReceivable(FinanceCommands.CreateReceivableFromBillCommand cmd) {
    var now = clock.instant();
    Receivable r = domainService.createReceivableFromBill(
        ids.getAsLong(), cmd.tenantId(), cmd.receivableNo(), cmd.customerId(), cmd.agreementId(),
        cmd.billId(), cmd.chargeType(), cmd.dueDate(), cmd.amount(), now);
    receivables.save(r);
    publisher.publish(List.of(new ReceivableCreatedEvent(
        r.id, r.tenantId, r.customerId, r.agreementId, r.chargeType, r.dueDate,
        r.receivableAmount, now)));
    return FinanceAssembler.toDto(r);
  }

  public CollectionDto recognizeCollection(FinanceCommands.RecognizeCollectionCommand cmd) {
    var now = clock.instant();
    CollectionRecord c = CollectionRecord.create(
        ids.getAsLong(), cmd.tenantId(), cmd.collectionNo(), cmd.customerId(),
        cmd.collectionType(), cmd.sourceType(), cmd.sourceId(), cmd.currency(),
        cmd.amount(), cmd.collectedAt() == null ? now : cmd.collectedAt());
    collections.save(c);
    publisher.publish(List.of(new CollectionCreatedEvent(
        c.id, c.tenantId, c.sourceType, Long.toString(c.sourceId), c.customerId,
        c.amount, c.currency, now)));
    return FinanceAssembler.toDto(c);
  }

  public AllocationDto allocate(FinanceCommands.AllocateCollectionCommand cmd) {
    var now = clock.instant();
    CollectionRecord collection = collections.findCollection(cmd.tenantId(), cmd.collectionId())
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    Receivable receivable = receivables.findReceivable(cmd.tenantId(), cmd.receivableId())
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    PaymentAllocation allocation = domainService.allocate(
        ids.getAsLong(), collection, receivable, cmd.amount(), cmd.currency(), cmd.operatorId(), now);
    collections.save(collection);
    receivables.save(receivable);
    allocations.insert(allocation);
    publisher.publish(List.of(new AllocationCreatedEvent(
        allocation.id, allocation.tenantId, allocation.collectionId, allocation.receivableId,
        allocation.allocationAmount, now)));
    return FinanceAssembler.toDto(allocation);
  }

  public AllocationReversal reverse(FinanceCommands.ReverseAllocationCommand cmd) {
    var now = clock.instant();
    PaymentAllocation allocation = allocations.findAllocation(cmd.tenantId(), cmd.allocationId())
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    CollectionRecord collection = collections.findCollection(cmd.tenantId(), allocation.collectionId)
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    Receivable receivable = receivables.findReceivable(cmd.tenantId(), allocation.receivableId)
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    AllocationReversal reversal = domainService.reverse(
        ids.getAsLong(), allocation, collection, receivable, cmd.reason(), cmd.operatorId(), now);
    collections.save(collection);
    receivables.save(receivable);
    allocations.reverse(allocation, reversal);
    publisher.publish(List.of(new AllocationReversedEvent(
        reversal.id(), reversal.tenantId(), reversal.originalAllocationId(),
        reversal.reversalAmount(), reversal.reason(), now)));
    return reversal;
  }

  public WriteOffRequest writeOff(FinanceCommands.WriteOffReceivableCommand cmd) {
    var now = clock.instant();
    Receivable receivable = receivables.findReceivable(cmd.tenantId(), cmd.receivableId())
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    WriteOffRequest request = domainService.writeOff(
        ids.getAsLong(), receivable, cmd.reason(), cmd.operatorId(), cmd.operatorId(), now);
    receivables.save(receivable);
    return request;
  }

  public RefundReservationDto reserveRefund(FinanceCommands.ReserveRefundCommand cmd) {
    var now = clock.instant();
    List<RefundReservationTarget> targets = cmd.targets() == null ? List.of()
        : cmd.targets().stream().map(t -> new RefundReservationTarget(
            t.targetType(), t.targetId(), t.reservedAmount())).toList();
    RefundAmountReservation reservation = RefundAmountReservation.reserve(
        ids.getAsLong(), cmd.tenantId(), cmd.reservationNo(), cmd.refundRequestId(),
        cmd.paymentOrderId(), cmd.originalPaymentTransactionId(), cmd.customerId(),
        cmd.currency(), cmd.requestedAmount(), cmd.reservedAmount(), cmd.expireAt(), targets);
    refundReservations.save(reservation);
    return FinanceAssembler.toDto(reservation);
  }

  public RefundReservationDto confirmRefund(FinanceCommands.ConfirmRefundCommand cmd) {
    RefundAmountReservation reservation = refundReservations
        .findByNo(cmd.tenantId(), cmd.reservationNo())
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    reservation.confirm(cmd.amount());
    refundReservations.save(reservation);
    return FinanceAssembler.toDto(reservation);
  }

  public RefundReservationDto releaseRefund(FinanceCommands.ReleaseRefundCommand cmd) {
    RefundAmountReservation reservation = refundReservations
        .findByNo(cmd.tenantId(), cmd.reservationNo())
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    reservation.release();
    refundReservations.save(reservation);
    return FinanceAssembler.toDto(reservation);
  }

  public UnidentifiedCollectionDto claimUnidentified(FinanceCommands.ClaimUnidentifiedCommand cmd) {
    var now = clock.instant();
    UnidentifiedCollection c = unidentifiedCollections.findUnidentified(cmd.tenantId(), cmd.unidentifiedId())
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    if (c.status == com.company.alop.finance.api.enums.UnidentifiedCollectionStatus.OPEN
        || c.status == com.company.alop.finance.api.enums.UnidentifiedCollectionStatus.MATCH_CANDIDATE) {
      c.submitClaim();
    }
    c.claim(cmd.customerId(), cmd.agreementId(), cmd.resultingCollectionId(),
        cmd.operatorId(), cmd.reason(), now);
    unidentifiedCollections.save(c);
    publisher.publish(List.of(new UnidentifiedCollectionClaimedEvent(
        c.id, c.tenantId, cmd.resultingCollectionId(), cmd.customerId(), now)));
    return FinanceAssembler.toDto(c);
  }

  public SecurityDepositDto settleDeposit(FinanceCommands.SettleDepositCommand cmd) {
    var now = clock.instant();
    SecurityDepositAccount account = deposits.findDeposit(cmd.tenantId(), cmd.depositAccountId())
        .orElseThrow(() -> new BusinessException(FinanceErrors.NOT_FOUND));
    domainService.settleDeposit(account, cmd.deductionTotal(), cmd.refundRemaining(), now);
    deposits.save(account);
    publisher.publish(List.of(new SecurityDepositSettledEvent(
        account.id, account.tenantId, account.agreementId, account.refundedAmount,
        account.deductedAmount, now)));
    return FinanceAssembler.toDto(account);
  }
}
