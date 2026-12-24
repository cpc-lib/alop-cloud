package com.company.alop.ap.application.saga;

import com.company.alop.ap.application.command.ApDomainEventPublisher;
import com.company.alop.ap.domain.event.PayoutFailedEvent;
import com.company.alop.ap.domain.event.PayoutSucceededEvent;
import com.company.alop.ap.domain.event.PayoutUnknownEvent;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.PayableAvailability;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import com.company.alop.ap.domain.payout.PayoutOrder;
import com.company.alop.ap.domain.payouttransaction.PayoutTransaction;
import com.company.alop.ap.domain.repository.PayableRepository;
import com.company.alop.ap.domain.repository.PaymentRequestRepository;
import com.company.alop.ap.domain.repository.PayoutOrderRepository;
import com.company.alop.ap.domain.service.PayoutExecutionDomainService;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Saga coordinator executing approved AP payment requests with INV-AP-5/INV-AP-6 safety:
 * UNKNOWN keeps the payout reservation, forbids blind retry/channel switching, and awaits provider query.
 */
public class PayoutExecutionSagaCoordinator {
  private final PayableRepository payableRepository;
  private final PaymentRequestRepository paymentRequestRepository;
  private final PayoutOrderRepository payoutOrderRepository;
  private final PayoutProviderPort providerPort;
  private final ApDomainEventPublisher eventPublisher;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final PayoutExecutionDomainService executionDomainService = new PayoutExecutionDomainService();

  public PayoutExecutionSagaCoordinator(
      PayableRepository payableRepository,
      PaymentRequestRepository paymentRequestRepository,
      PayoutOrderRepository payoutOrderRepository,
      PayoutProviderPort providerPort,
      ApDomainEventPublisher eventPublisher,
      LongSupplier idGenerator,
      Clock clock) {
    this.payableRepository = Objects.requireNonNull(payableRepository, "payableRepository must not be null");
    this.paymentRequestRepository =
        Objects.requireNonNull(paymentRequestRepository, "paymentRequestRepository must not be null");
    this.payoutOrderRepository =
        Objects.requireNonNull(payoutOrderRepository, "payoutOrderRepository must not be null");
    this.providerPort = Objects.requireNonNull(providerPort, "providerPort must not be null");
    this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record ExecutionResult(
      PayoutOrder payoutOrder, PayoutTransaction transaction, boolean reservationHeld) {}

  public ExecutionResult execute(
      long tenantId, long requestId, String payoutNo, String channel, String providerRequestNo) {
    PaymentRequest request = paymentRequestRepository.findById(tenantId, requestId)
        .orElseThrow(() -> new ApDomainException("AP_REQUEST_NOT_FOUND", "payment request not found"));

    Optional<PayoutOrder> existingOpt = payoutOrderRepository.findByProviderRequestNo(tenantId, providerRequestNo);
    if (existingOpt.isPresent()) {
      PayoutOrder existing = existingOpt.get();
      executionDomainService.ensureChannelSwitchAllowed(existing, channel);
      return new ExecutionResult(existing, null, existing.reservationHeld());
    }

    Map<Long, Payable> payablesById = loadPayables(tenantId, request);
    List<PayableAvailability> availabilities = payablesById.values().stream()
        .map(p -> new PayableAvailability(p.id(), p.supplierId(), p.outstandingAmount(), p.status()))
        .toList();

    int reqVersion = request.version();
    request.beginProcessing(availabilities);
    if (!paymentRequestRepository.save(request, reqVersion)) {
      throw new ApDomainException("AP_OPTIMISTIC_LOCK_CONFLICT", "concurrent payment request update");
    }

    PayoutOrder order = PayoutOrder.initiated(
        payoutNo, request.id(), channel, providerRequestNo, request.requestedAmount());
    order.startProcessing();
    payoutOrderRepository.save(order, 0);

    Instant now = clock.instant();
    PayoutProviderPort.PayoutSubmitResponse response = providerPort.submitPayout(
        tenantId, payoutNo, channel, providerRequestNo, request.requestedAmount());
    if (response == null || response.result() == null
        || response.result() == PayoutProviderPort.ProviderResult.UNKNOWN) {
      int orderVersion = order.version();
      order.markUnknown(now);
      payoutOrderRepository.save(order, orderVersion);
      int nextReqVersion = request.version();
      request.markUnknown();
      paymentRequestRepository.save(request, nextReqVersion);
      eventPublisher.publish(new PayoutUnknownEvent(
          UUID.randomUUID().toString(), tenantId, order.payoutNo(), request.id(),
          order.channel(), order.providerRequestNo(), order.amount(), now));
      return new ExecutionResult(order, null, order.reservationHeld());
    }

    if (response.result() == PayoutProviderPort.ProviderResult.FAILED) {
      int orderVersion = order.version();
      order.markFailed(now);
      payoutOrderRepository.save(order, orderVersion);
      int nextReqVersion = request.version();
      request.markFailed();
      paymentRequestRepository.save(request, nextReqVersion);
      eventPublisher.publish(new PayoutFailedEvent(
          UUID.randomUUID().toString(), tenantId, order.payoutNo(), request.id(),
          order.channel(), order.amount(), response.message(), now));
      return new ExecutionResult(order, null, order.reservationHeld());
    }

    int orderVersion = order.version();
    order.markSuccess(now);
    payoutOrderRepository.save(order, orderVersion);
    int nextReqVersion = request.version();
    request.markSuccess();
    paymentRequestRepository.save(request, nextReqVersion);

    PayoutTransaction tx = executionDomainService.applyConfirmedPayout(
        idGenerator.getAsLong(), request, order, payablesById,
        response.providerMerchantId(), response.channelTradeNo(), now);
    for (Payable payable : payablesById.values()) {
      payableRepository.save(payable, payable.version() - 1);
    }
    eventPublisher.publish(new PayoutSucceededEvent(
        UUID.randomUUID().toString(), tenantId, order.payoutNo(), request.id(),
        order.channel(), tx.providerMerchantId(), tx.channelTradeNo(),
        tx.amount(), tx.lateSuccess(), now));
    return new ExecutionResult(order, tx, false);
  }

  private Map<Long, Payable> loadPayables(long tenantId, PaymentRequest request) {
    Map<Long, Payable> map = new HashMap<>();
    for (PaymentRequestItem item : request.items()) {
      Payable payable = payableRepository.findById(tenantId, item.payableId())
          .orElseThrow(() -> new ApDomainException("AP_PAYABLE_NOT_FOUND", "payable not found"));
      map.put(payable.id(), payable);
    }
    return map;
  }
}
