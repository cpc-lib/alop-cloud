package com.company.alop.ap.application.command;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.domain.approval.ApprovalDecision;
import com.company.alop.ap.domain.approval.PaymentRequestApproval;
import com.company.alop.ap.domain.event.PayableAdjustedEvent;
import com.company.alop.ap.domain.event.PayableCreatedEvent;
import com.company.alop.ap.domain.event.PayableStatusChangedEvent;
import com.company.alop.ap.domain.event.PaymentRequestApprovedEvent;
import com.company.alop.ap.domain.event.PaymentRequestCreatedEvent;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.PayableAvailability;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import com.company.alop.ap.domain.policy.SourceIsolationPolicy;
import com.company.alop.ap.domain.repository.PayableRepository;
import com.company.alop.ap.domain.repository.PaymentRequestRepository;
import com.company.alop.ap.domain.supplier.Supplier;
import com.company.alop.ap.domain.supplier.SupplierBankAccount;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Application command handler orchestrating AP domain aggregates, optimistic-CAS saves,
 * source-isolation checks, and domain event publishing.
 */
public class ApCommandHandler {
  private final PayableRepository payableRepository;
  private final PaymentRequestRepository paymentRequestRepository;
  private final ApDomainEventPublisher eventPublisher;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final SourceIsolationPolicy sourceIsolationPolicy = new SourceIsolationPolicy();

  public ApCommandHandler(
      PayableRepository payableRepository,
      PaymentRequestRepository paymentRequestRepository,
      ApDomainEventPublisher eventPublisher,
      LongSupplier idGenerator,
      Clock clock) {
    this.payableRepository = Objects.requireNonNull(payableRepository, "payableRepository must not be null");
    this.paymentRequestRepository =
        Objects.requireNonNull(paymentRequestRepository, "paymentRequestRepository must not be null");
    this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public Supplier createSupplier(ApCommands.CreateSupplierCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    SupplierBankAccount bankAccount = null;
    if (cmd.bankName() != null || cmd.bankAccountCiphertext() != null || cmd.bankAccountHash() != null) {
      bankAccount = new SupplierBankAccount(
          cmd.bankName(), cmd.bankAccountCiphertext(), cmd.bankAccountHash());
    }
    return Supplier.create(
        idGenerator.getAsLong(),
        cmd.tenantId(),
        cmd.supplierNo(),
        cmd.supplierName(),
        cmd.supplierType(),
        cmd.taxNo(),
        bankAccount,
        clock.instant());
  }

  public Payable createPayable(ApCommands.CreatePayableCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    String sourceType = sourceIsolationPolicy.validateAndNormalizeSourceType(cmd.sourceType());
    if (payableRepository.findBySource(cmd.tenantId(), sourceType, cmd.sourceId()).isPresent()) {
      throw new ApDomainException(
          "AP_PAYABLE_ALREADY_CONSUMED",
          "source already consumed for tenant: " + sourceType + ":" + cmd.sourceId());
    }
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    Payable payable = Payable.open(
        id, cmd.tenantId(), cmd.payableNo(), cmd.supplierId(),
        sourceType, cmd.sourceId(), cmd.originalAmount(), cmd.dueDate());
    if (!payableRepository.save(payable, 0)) {
      throw new ApDomainException("AP_OPTIMISTIC_LOCK_CONFLICT", "failed to persist payable");
    }
    eventPublisher.publish(new PayableCreatedEvent(
        UUID.randomUUID().toString(), cmd.tenantId(), payable.id(), payable.payableNo(),
        payable.supplierId(), payable.sourceType(), payable.sourceId(),
        payable.originalAmount(), payable.dueDate(), now));
    return payable;
  }

  public Payable adjustPayable(ApCommands.AdjustPayableCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    Payable payable = payableRepository.findById(cmd.tenantId(), cmd.payableId())
        .orElseThrow(() -> new ApDomainException("AP_PAYABLE_NOT_FOUND", "payable not found"));
    int expectedVersion = payable.version();
    payable.adjust(cmd.adjustmentDelta());
    if (!payableRepository.save(payable, expectedVersion)) {
      throw new ApDomainException("AP_OPTIMISTIC_LOCK_CONFLICT", "concurrent payable update");
    }
    eventPublisher.publish(new PayableAdjustedEvent(
        UUID.randomUUID().toString(), cmd.tenantId(), payable.id(),
        cmd.adjustmentDelta(), payable.payableAmount(), payable.outstandingAmount(),
        cmd.reason(), clock.instant()));
    return payable;
  }

  public Payable cancelPayable(ApCommands.CancelPayableCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    Payable payable = payableRepository.findById(cmd.tenantId(), cmd.payableId())
        .orElseThrow(() -> new ApDomainException("AP_PAYABLE_NOT_FOUND", "payable not found"));
    PayableStatus previous = payable.status();
    int expectedVersion = payable.version();
    payable.cancel();
    if (!payableRepository.save(payable, expectedVersion)) {
      throw new ApDomainException("AP_OPTIMISTIC_LOCK_CONFLICT", "concurrent payable update");
    }
    eventPublisher.publish(new PayableStatusChangedEvent(
        UUID.randomUUID().toString(), cmd.tenantId(), payable.id(),
        previous, payable.status(), cmd.reason(), clock.instant()));
    return payable;
  }

  public Payable writeOffPayable(ApCommands.WriteOffPayableCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    if (cmd.approvalRef() == null || cmd.approvalRef().isBlank()) {
      throw new IllegalArgumentException("approvalRef is required for write-off");
    }
    Payable payable = payableRepository.findById(cmd.tenantId(), cmd.payableId())
        .orElseThrow(() -> new ApDomainException("AP_PAYABLE_NOT_FOUND", "payable not found"));
    PayableStatus previous = payable.status();
    int expectedVersion = payable.version();
    payable.writeOff();
    if (!payableRepository.save(payable, expectedVersion)) {
      throw new ApDomainException("AP_OPTIMISTIC_LOCK_CONFLICT", "concurrent payable update");
    }
    eventPublisher.publish(new PayableStatusChangedEvent(
        UUID.randomUUID().toString(), cmd.tenantId(), payable.id(),
        previous, payable.status(), cmd.reason(), clock.instant()));
    return payable;
  }

  public PaymentRequest createAndSubmitPaymentRequest(ApCommands.CreatePaymentRequestCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    long requestId = idGenerator.getAsLong();
    PaymentRequest request = PaymentRequest.draft(
        requestId, cmd.tenantId(), cmd.requestNo(), cmd.supplierId(),
        cmd.requestedAmount(), cmd.items());
    List<PayableAvailability> availabilities = new ArrayList<>();
    Set<Long> overlapping = new HashSet<>();
    for (PaymentRequestItem item : cmd.items()) {
      Payable payable = payableRepository.findById(cmd.tenantId(), item.payableId())
          .orElseThrow(() -> new ApDomainException("AP_PAYABLE_NOT_FOUND", "payable not found"));
      availabilities.add(new PayableAvailability(
          payable.id(), payable.supplierId(), payable.outstandingAmount(), payable.status()));
      if (paymentRequestRepository.hasActiveRequestForPayable(cmd.tenantId(), item.payableId())) {
        overlapping.add(item.payableId());
      }
    }
    request.submit(availabilities, overlapping);
    if (!paymentRequestRepository.save(request, 0)) {
      throw new ApDomainException("AP_OPTIMISTIC_LOCK_CONFLICT", "failed to save payment request");
    }
    eventPublisher.publish(new PaymentRequestCreatedEvent(
        UUID.randomUUID().toString(), cmd.tenantId(), request.id(), request.requestNo(),
        request.supplierId(), request.requestedAmount(), clock.instant()));
    return request;
  }

  public PaymentRequestApproval approvePaymentRequest(ApCommands.ApprovePaymentRequestCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    PaymentRequest request = paymentRequestRepository.findById(cmd.tenantId(), cmd.requestId())
        .orElseThrow(() -> new ApDomainException("AP_REQUEST_NOT_FOUND", "payment request not found"));
    int expectedVersion = request.version();
    request.approve(cmd.workflowInstanceId());
    if (!paymentRequestRepository.save(request, expectedVersion)) {
      throw new ApDomainException("AP_OPTIMISTIC_LOCK_CONFLICT", "concurrent payment request update");
    }
    Instant now = clock.instant();
    eventPublisher.publish(new PaymentRequestApprovedEvent(
        UUID.randomUUID().toString(), cmd.tenantId(), request.id(),
        cmd.workflowInstanceId(), cmd.workflowDecisionId(), now));
    return new PaymentRequestApproval(
        idGenerator.getAsLong(),
        cmd.tenantId(),
        request.id(),
        cmd.workflowInstanceId(),
        cmd.workflowDecisionId(),
        cmd.approverId(),
        ApprovalDecision.APPROVED,
        cmd.comment(),
        now);
  }
}
