package cc.ivera.alop.ap.application.saga;

import cc.ivera.alop.ap.application.command.ApDomainEventPublisher;
import cc.ivera.alop.ap.domain.event.PayoutFailedEvent;
import cc.ivera.alop.ap.domain.event.PayoutSucceededEvent;
import cc.ivera.alop.ap.domain.event.PayoutUnknownEvent;
import cc.ivera.alop.ap.domain.model.ApDomainException;
import cc.ivera.alop.ap.domain.model.PayableAvailability;
import cc.ivera.alop.ap.domain.payable.Payable;
import cc.ivera.alop.ap.domain.paymentrequest.PaymentRequest;
import cc.ivera.alop.ap.domain.paymentrequest.PaymentRequestItem;
import cc.ivera.alop.ap.domain.payout.PayoutOrder;
import cc.ivera.alop.ap.domain.payouttransaction.PayoutTransaction;
import cc.ivera.alop.ap.domain.repository.PayableRepository;
import cc.ivera.alop.ap.domain.repository.PaymentRequestRepository;
import cc.ivera.alop.ap.domain.repository.PayoutOrderRepository;
import cc.ivera.alop.ap.domain.service.PayoutExecutionDomainService;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Durable Saga coordinator executing approved AP payment requests with INV-AP-5/INV-AP-6 safety.
 *
 * <p>Driven by {@link DurableSagaExecutor} over {@code saga_instance}/{@code saga_step}:
 * <ul>
 *   <li>Step 1 ({@code begin_payout_processing}) locks request/order state with reverse compensation on failure.</li>
 *   <li>Step 2 ({@code submit_provider_payout}) submits once; {@code UNKNOWN} parks in
 *       {@link cc.ivera.alop.framework.saga.SagaStatus#MANUAL_INTERVENTION} with zero blind retry
 *       and keeps the payout reservation held.</li>
 *   <li>Step 3 ({@code settle_confirmed_payout}) settles payables; crash recovery resumes here
 *       without ever re-submitting funds to the provider.</li>
 * </ul>
 */
public class PayoutExecutionSagaCoordinator {

  public static final String SAGA_TYPE = "ap.payout.execution";
  public static final String STEP_BEGIN_PROCESSING = "begin_payout_processing";
  public static final String STEP_SUBMIT_PROVIDER = "submit_provider_payout";
  public static final String STEP_SETTLE_PAYABLES = "settle_confirmed_payout";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final PayableRepository payableRepository;
  private final PaymentRequestRepository paymentRequestRepository;
  private final PayoutOrderRepository payoutOrderRepository;
  private final PayoutProviderPort providerPort;
  private final ApDomainEventPublisher eventPublisher;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;
  private final PayoutExecutionDomainService executionDomainService = new PayoutExecutionDomainService();

  public PayoutExecutionSagaCoordinator(
      PayableRepository payableRepository,
      PaymentRequestRepository paymentRequestRepository,
      PayoutOrderRepository payoutOrderRepository,
      PayoutProviderPort providerPort,
      ApDomainEventPublisher eventPublisher,
      LongSupplier idGenerator,
      Clock clock,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.payableRepository = Objects.requireNonNull(payableRepository, "payableRepository must not be null");
    this.paymentRequestRepository =
        Objects.requireNonNull(paymentRequestRepository, "paymentRequestRepository must not be null");
    this.payoutOrderRepository =
        Objects.requireNonNull(payoutOrderRepository, "payoutOrderRepository must not be null");
    this.providerPort = Objects.requireNonNull(providerPort, "providerPort must not be null");
    this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public record ExecutionResult(
      PayoutOrder payoutOrder, PayoutTransaction transaction, boolean reservationHeld) {}

  public record PayoutSagaPayload(
      long tenantId,
      long requestId,
      String payoutNo,
      String channel,
      String providerRequestNo,
      String providerResult,
      String providerMerchantId,
      String channelTradeNo,
      String failureMessage) {

    PayoutSagaPayload withProviderOutcome(
        String result, String merchantId, String tradeNo, String message) {
      return new PayoutSagaPayload(
          tenantId, requestId, payoutNo, channel, providerRequestNo,
          result, merchantId, tradeNo, message);
    }
  }

  public ExecutionResult execute(
      long tenantId, long requestId, String payoutNo, String channel, String providerRequestNo) {
    PaymentRequest request = paymentRequestRepository.findById(tenantId, requestId)
        .orElseThrow(() -> new ApDomainException("AP_REQUEST_NOT_FOUND", "payment request not found"));

    Optional<PayoutOrder> existingOpt = payoutOrderRepository.findByProviderRequestNo(tenantId, providerRequestNo);
    if (existingOpt.isPresent()) {
      PayoutOrder existing = existingOpt.get();
      executionDomainService.ensureChannelSwitchAllowed(existing, channel);
      Optional<SagaInstance> existingSaga = findSaga(tenantId, providerRequestNo);
      if (existingSaga.isEmpty() || existingSaga.get().status().isTerminal()) {
        return new ExecutionResult(existing, null, existing.reservationHeld());
      }
    }

    AtomicReference<PayoutTransaction> txRef = new AtomicReference<>();
    AtomicReference<ApDomainException> domainErr = new AtomicReference<>();
    SagaDefinition definition = buildDefinition(txRef, domainErr);
    PayoutSagaPayload initial = new PayoutSagaPayload(
        tenantId, requestId, payoutNo, channel, providerRequestNo, null, null, null, null);

    withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, providerRequestNo, toJson(initial)));

    if (domainErr.get() != null) {
      throw domainErr.get();
    }
    PayoutOrder order = payoutOrderRepository.findByProviderRequestNo(tenantId, providerRequestNo)
        .orElseThrow(() -> new ApDomainException("AP_PAYOUT_NOT_FOUND", "payout order not persisted"));
    return new ExecutionResult(order, txRef.get(), order.reservationHeld());
  }

  public Optional<SagaInstance> findSaga(long tenantId, String providerRequestNo) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, providerRequestNo));
  }

  public SagaDefinition recoveryDefinition() {
    return buildDefinition(new AtomicReference<>(), new AtomicReference<>());
  }

  private SagaDefinition buildDefinition(
      AtomicReference<PayoutTransaction> txRef,
      AtomicReference<ApDomainException> domainErr) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_BEGIN_PROCESSING,
            1,
            ctx -> {
              PayoutSagaPayload p = fromJson(ctx.payloadJson(), PayoutSagaPayload.class);
              try {
                PaymentRequest request = paymentRequestRepository.findById(p.tenantId(), p.requestId())
                    .orElseThrow(() -> new ApDomainException("AP_REQUEST_NOT_FOUND", "payment request not found"));
                if (payoutOrderRepository.findByProviderRequestNo(p.tenantId(), p.providerRequestNo()).isPresent()) {
                  return SagaStepResult.completed();
                }
                Map<Long, Payable> payablesById = loadPayables(p.tenantId(), request);
                List<PayableAvailability> availabilities = payablesById.values().stream()
                    .map(pb -> new PayableAvailability(pb.id(), pb.supplierId(), pb.outstandingAmount(), pb.status()))
                    .toList();
                int reqVersion = request.version();
                request.beginProcessing(availabilities);
                if (!paymentRequestRepository.save(request, reqVersion)) {
                  throw new ApDomainException("AP_OPTIMISTIC_LOCK_CONFLICT", "concurrent payment request update");
                }
                PayoutOrder order = PayoutOrder.initiated(
                    p.payoutNo(), request.id(), p.channel(), p.providerRequestNo(), request.requestedAmount());
                order.startProcessing();
                if (!payoutOrderRepository.save(order, 0)) {
                  return SagaStepResult.retryableFailure("AP_PAYOUT_ORDER_OPTIMISTIC_CONFLICT");
                }
                return SagaStepResult.completed();
              } catch (ApDomainException ex) {
                domainErr.set(ex);
                return SagaStepResult.compensate(ex.code());
              }
            },
            ctx -> {
              PayoutSagaPayload p = fromJson(ctx.payloadJson(), PayoutSagaPayload.class);
              Instant now = clock.instant();
              payoutOrderRepository.findByProviderRequestNo(p.tenantId(), p.providerRequestNo())
                  .ifPresent(order -> {
                    if (order.reservationHeld()) {
                      int v = order.version();
                      order.markFailed(now);
                      if (!payoutOrderRepository.save(order, v)) {
                        throw new IllegalStateException("CAS conflict compensating AP payoutOrder " + order.payoutNo());
                      }
                    }
                  });
              paymentRequestRepository.findById(p.tenantId(), p.requestId())
                  .ifPresent(req -> {
                    if (req.status().name().equals("PROCESSING")) {
                      int v = req.version();
                      req.markFailed();
                      if (!paymentRequestRepository.save(req, v)) {
                        throw new IllegalStateException("CAS conflict compensating AP paymentRequest " + req.id());
                      }
                    }
                  });
            }),
        new SagaDefinition.Step(
            STEP_SUBMIT_PROVIDER,
            2,
            ctx -> {
              PayoutSagaPayload p = fromJson(ctx.payloadJson(), PayoutSagaPayload.class);
              PaymentRequest request = paymentRequestRepository.findById(p.tenantId(), p.requestId())
                  .orElseThrow(() -> new ApDomainException("AP_REQUEST_NOT_FOUND", "payment request not found"));
              PayoutOrder order = payoutOrderRepository.findByProviderRequestNo(p.tenantId(), p.providerRequestNo())
                  .orElseThrow(() -> new ApDomainException("AP_PAYOUT_NOT_FOUND", "payout order not found"));
              Instant now = clock.instant();
              PayoutProviderPort.PayoutSubmitResponse response = providerPort.submitPayout(
                  p.tenantId(), p.payoutNo(), p.channel(), p.providerRequestNo(), request.requestedAmount());
              if (response == null || response.result() == null
                  || response.result() == PayoutProviderPort.ProviderResult.UNKNOWN) {
                int orderVersion = order.version();
                order.markUnknown(now);
                if (!payoutOrderRepository.save(order, orderVersion)) {
                  payoutOrderRepository.findByProviderRequestNo(p.tenantId(), p.providerRequestNo())
                      .ifPresent(fresh -> {
                        if (!fresh.status().name().equals("UNKNOWN")) {
                          int fv = fresh.version();
                          fresh.markUnknown(now);
                          payoutOrderRepository.save(fresh, fv);
                        }
                      });
                }
                int nextReqVersion = request.version();
                request.markUnknown();
                if (!paymentRequestRepository.save(request, nextReqVersion)) {
                  paymentRequestRepository.findById(p.tenantId(), p.requestId())
                      .ifPresent(fresh -> {
                        if (!fresh.status().name().equals("UNKNOWN")) {
                          int fv = fresh.version();
                          fresh.markUnknown();
                          paymentRequestRepository.save(fresh, fv);
                        }
                      });
                }
                eventPublisher.publish(new PayoutUnknownEvent(
                    UUID.randomUUID().toString(), p.tenantId(), order.payoutNo(), request.id(),
                    order.channel(), order.providerRequestNo(), order.amount(), now));
                return SagaStepResult.unknown(
                    "AP payout provider outcome UNKNOWN for payoutNo=" + p.payoutNo()
                        + "; reservation held");
              }
              if (response.result() == PayoutProviderPort.ProviderResult.FAILED) {
                eventPublisher.publish(new PayoutFailedEvent(
                    UUID.randomUUID().toString(), p.tenantId(), order.payoutNo(), request.id(),
                    order.channel(), order.amount(), response.message(), now));
                return SagaStepResult.compensate(
                    response.message() == null ? "PROVIDER_PAYOUT_FAILED" : response.message());
              }
              PayoutSagaPayload enriched = p.withProviderOutcome(
                  "SUCCESS", response.providerMerchantId(), response.channelTradeNo(), null);
              return SagaStepResult.completedWithPayload(toJson(enriched));
            },
            null),
        new SagaDefinition.Step(
            STEP_SETTLE_PAYABLES,
            3,
            ctx -> {
              PayoutSagaPayload p = fromJson(ctx.payloadJson(), PayoutSagaPayload.class);
              PaymentRequest request = paymentRequestRepository.findById(p.tenantId(), p.requestId())
                  .orElseThrow(() -> new ApDomainException("AP_REQUEST_NOT_FOUND", "payment request not found"));
              PayoutOrder order = payoutOrderRepository.findByProviderRequestNo(p.tenantId(), p.providerRequestNo())
                  .orElseThrow(() -> new ApDomainException("AP_PAYOUT_NOT_FOUND", "payout order not found"));
              Map<Long, Payable> payablesById = loadPayables(p.tenantId(), request);
              Instant now = clock.instant();
              if (!order.status().name().equals("SUCCESS")) {
                int orderVersion = order.version();
                order.markSuccess(now);
                if (!payoutOrderRepository.save(order, orderVersion)) {
                  return SagaStepResult.retryableFailure("AP_PAYOUT_ORDER_SETTLE_CAS_CONFLICT");
                }
              }
              if (!request.status().name().equals("PAID") && !request.status().name().equals("SUCCESS")) {
                int nextReqVersion = request.version();
                request.markSuccess();
                if (!paymentRequestRepository.save(request, nextReqVersion)) {
                  return SagaStepResult.retryableFailure("AP_PAYMENT_REQUEST_SETTLE_CAS_CONFLICT");
                }
              }
              PayoutTransaction tx = executionDomainService.applyConfirmedPayout(
                  idGenerator.getAsLong(), request, order, payablesById,
                  p.providerMerchantId(), p.channelTradeNo(), now);
              List<Payable> sortedPayables = payablesById.values().stream()
                  .sorted(java.util.Comparator.comparingLong(Payable::id))
                  .toList();
              for (Payable payable : sortedPayables) {
                if (!payableRepository.save(payable, payable.version() - 1)) {
                  return SagaStepResult.retryableFailure(
                      "AP_PAYABLE_SETTLE_CAS_CONFLICT:payableId=" + payable.id());
                }
              }
              txRef.set(tx);
              eventPublisher.publish(new PayoutSucceededEvent(
                  UUID.randomUUID().toString(), p.tenantId(), order.payoutNo(), request.id(),
                  order.channel(), tx.providerMerchantId(), tx.channelTradeNo(),
                  tx.amount(), tx.lateSuccess(), now));
              return SagaStepResult.completed();
            },
            null));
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

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable AP payout saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize AP payout saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize AP payout saga payload", ex);
    }
  }
}
