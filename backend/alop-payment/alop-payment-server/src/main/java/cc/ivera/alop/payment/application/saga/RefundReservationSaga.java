package cc.ivera.alop.payment.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.payment.api.enums.PaymentScene;
import cc.ivera.alop.payment.api.enums.ProviderResultType;
import cc.ivera.alop.payment.api.enums.RefundOrderStatus;
import cc.ivera.alop.payment.domain.model.Money;
import cc.ivera.alop.payment.domain.model.PaymentDomainException;
import cc.ivera.alop.payment.domain.paymentorder.PaymentOrder;
import cc.ivera.alop.payment.domain.refund.RefundOrder;
import cc.ivera.alop.payment.domain.repository.RefundOrderRepository;
import cc.ivera.alop.payment.domain.service.RefundDomainService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Refund Financial Reservation saga coordinator between {@code alop-payment} and Finance.
 *
 * <p>Backed by {@link DurableSagaExecutor} over {@code saga_instance}/{@code saga_step} so every
 * step is persisted before moving forward, crashes resume without repeating settled steps, and
 * {@code UNKNOWN} provider outcomes park in {@link SagaStatus#MANUAL_INTERVENTION} without
 * releasing or blindly retrying the Finance reservation (ADR-013, DOMAIN-SPEC sections 19 & 21).
 */
public final class RefundReservationSaga {

  public static final String SAGA_TYPE_RESERVE_SUBMIT = "payment.refund.reserve_submit";
  public static final String SAGA_TYPE_SETTLE_OUTCOME = "payment.refund.settle_outcome";
  public static final String SAGA_TYPE_CANCEL = "payment.refund.cancel";

  public static final String STEP_RESERVE_FINANCE = "reserve_finance_amount";
  public static final String STEP_SUBMIT_REFUND = "submit_refund_order";
  public static final String STEP_APPLY_OUTCOME = "apply_provider_outcome";
  public static final String STEP_SETTLE_FINANCE = "settle_finance_reservation";
  public static final String STEP_CANCEL_REFUND = "cancel_refund_order";
  public static final String STEP_RELEASE_FINANCE = "release_finance_reservation";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final FinanceRefundReservationPort financePort;
  private final RefundDomainService refundDomainService;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;
  private final RefundOrderRepository refundOrderRepository;

  public RefundReservationSaga(
      FinanceRefundReservationPort financePort,
      RefundDomainService refundDomainService,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this(financePort, refundDomainService, dataSource, sagaStore, sagaExecutor, null);
  }

  public RefundReservationSaga(
      FinanceRefundReservationPort financePort,
      RefundDomainService refundDomainService,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor,
      RefundOrderRepository refundOrderRepository) {
    this.financePort = Objects.requireNonNull(financePort, "financePort must not be null");
    this.refundDomainService =
        Objects.requireNonNull(refundDomainService, "refundDomainService must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
    this.refundOrderRepository = refundOrderRepository;
  }

  public record OutcomeResult(
      boolean reservationKept, boolean reservationConfirmed, boolean reservationReleased) {}

  public record ReserveSubmitPayload(
      long tenantId,
      long paymentOrderId,
      long refundOrderId,
      String refundRequestId,
      BigDecimal amount,
      String currency,
      String scene,
      String reservationId) {

    ReserveSubmitPayload withReservationId(String newReservationId) {
      return new ReserveSubmitPayload(
          tenantId, paymentOrderId, refundOrderId, refundRequestId, amount, currency, scene,
          newReservationId);
    }
  }

  public record OutcomePayload(
      long tenantId,
      long paymentOrderId,
      long refundOrderId,
      String refundNo,
      String reservationId,
      String resultType) {}

  public record CancelPayload(
      long tenantId,
      long refundOrderId,
      String reservationId,
      String reason) {}

  /**
   * Durably reserves refundable amount in Finance and submits the {@link RefundOrder}.
   *
   * <p>Domain rejection during submission immediately triggers reverse compensation releasing the
   * Finance reservation; transient errors persist {@code RETRY_WAIT} for crash-safe resumption.
   */
  public String reserveAndSubmit(
      PaymentOrder paymentOrder,
      RefundOrder refundOrder,
      Money alreadySuccessOrReserved,
      String refundRequestId,
      PaymentScene scene) {
    Objects.requireNonNull(paymentOrder, "paymentOrder must not be null");
    Objects.requireNonNull(refundOrder, "refundOrder must not be null");
    Objects.requireNonNull(alreadySuccessOrReserved, "alreadySuccessOrReserved must not be null");
    Objects.requireNonNull(scene, "scene must not be null");
    if (refundRequestId == null || refundRequestId.isBlank()) {
      throw new IllegalArgumentException("refundRequestId must not be blank");
    }

    AtomicReference<PaymentDomainException> domainRejection = new AtomicReference<>();
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE_RESERVE_SUBMIT,
        reserveFinanceStep(),
        new SagaDefinition.Step(
            STEP_SUBMIT_REFUND,
            2,
            ctx -> {
              ReserveSubmitPayload payload = fromJson(ctx.payloadJson(), ReserveSubmitPayload.class);
              String reservationId = resolveReservationId(payload, refundOrder);
              if (refundOrder.status() != RefundOrderStatus.DRAFT
                  && reservationId != null
                  && reservationId.equals(refundOrder.refundReservationId())) {
                return SagaStepResult.completed();
              }
              try {
                refundDomainService.submitRefund(
                    paymentOrder, refundOrder, alreadySuccessOrReserved, reservationId, scene);
                return SagaStepResult.completed();
              } catch (PaymentDomainException ex) {
                domainRejection.set(ex);
                return SagaStepResult.compensate(ex.code() + ": " + ex.getMessage());
              }
            },
            null));

    ReserveSubmitPayload initialPayload = new ReserveSubmitPayload(
        paymentOrder.tenantId(),
        paymentOrder.id(),
        refundOrder.id(),
        refundRequestId,
        refundOrder.amount().amount(),
        refundOrder.amount().currency(),
        scene.name(),
        refundOrder.refundReservationId());

    SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
        conn, definition, paymentOrder.tenantId(), refundRequestId, toJson(initialPayload)));

    if (domainRejection.get() != null) {
      throw domainRejection.get();
    }
    if (instance.status() != SagaStatus.COMPLETED) {
      throw new IllegalStateException(
          "Refund reserve/submit saga did not complete: status=" + instance.status()
              + ", error=" + instance.lastError());
    }
    ReserveSubmitPayload finalPayload = fromJson(instance.payloadJson(), ReserveSubmitPayload.class);
    return resolveReservationId(finalPayload, refundOrder);
  }

  /**
   * Durably applies the verified provider refund outcome and settles the Finance reservation.
   *
   * <p>{@link ProviderResultType#UNKNOWN} parks the saga in {@link SagaStatus#MANUAL_INTERVENTION}
   * without settling or releasing the Finance reservation and is never retried blindly.
   */
  public OutcomeResult handleProviderOutcome(
      PaymentOrder paymentOrder,
      RefundOrder refundOrder,
      String refundNo,
      ProviderResultType resultType,
      Instant now) {
    Objects.requireNonNull(paymentOrder, "paymentOrder must not be null");
    Objects.requireNonNull(refundOrder, "refundOrder must not be null");
    Objects.requireNonNull(resultType, "resultType must not be null");
    Objects.requireNonNull(now, "now must not be null");
    if (refundNo == null || refundNo.isBlank()) {
      throw new IllegalArgumentException("refundNo must not be blank");
    }

    String sagaKey = outcomeSagaKey(refundNo, resultType);
    OutcomePayload initialPayload = new OutcomePayload(
        paymentOrder.tenantId(),
        paymentOrder.id(),
        refundOrder.id(),
        refundNo,
        refundOrder.refundReservationId(),
        resultType.name());

    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE_SETTLE_OUTCOME,
        new SagaDefinition.Step(
            STEP_APPLY_OUTCOME,
            1,
            ctx -> {
              boolean keepReservation = applyOutcomeIdempotently(
                  paymentOrder, refundOrder, resultType, now);
              if (keepReservation) {
                return SagaStepResult.unknown(
                    "Provider refund outcome UNKNOWN for refundNo=" + refundNo
                        + "; finance reservation kept");
              }
              return SagaStepResult.completed();
            },
            null),
        settleFinanceReservationStep());

    SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
        conn, definition, paymentOrder.tenantId(), sagaKey, toJson(initialPayload)));

    if (resultType == ProviderResultType.UNKNOWN) {
      return new OutcomeResult(true, false, false);
    }
    if (resultType == ProviderResultType.SUCCESS) {
      return instance.status() == SagaStatus.COMPLETED
          ? new OutcomeResult(false, true, false)
          : new OutcomeResult(true, false, false);
    }
    if (resultType == ProviderResultType.FAILED) {
      return instance.status() == SagaStatus.COMPLETED
          ? new OutcomeResult(false, false, true)
          : new OutcomeResult(true, false, false);
    }
    return new OutcomeResult(true, false, false);
  }

  /**
   * Durably cancels the refund order and releases any held Finance reservation idempotently.
   */
  public void cancelRefund(RefundOrder refundOrder, String reason) {
    Objects.requireNonNull(refundOrder, "refundOrder must not be null");
    String normalizedReason = (reason == null || reason.isBlank()) ? "CANCELLED" : reason;
    String sagaKey = cancelSagaKey(refundOrder.id());
    CancelPayload initialPayload = new CancelPayload(
        refundOrder.tenantId(),
        refundOrder.id(),
        refundOrder.refundReservationId(),
        normalizedReason);

    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE_CANCEL,
        new SagaDefinition.Step(
            STEP_CANCEL_REFUND,
            1,
            ctx -> {
              if (refundOrder.status() != RefundOrderStatus.CANCELLED) {
                refundOrder.cancel();
              }
              return SagaStepResult.completed();
            },
            null),
        releaseCancelledFinanceReservationStep());

    SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
        conn, definition, refundOrder.tenantId(), sagaKey, toJson(initialPayload)));
    if (instance.status() != SagaStatus.COMPLETED) {
      throw new IllegalStateException(
          "Refund cancel saga did not complete: status=" + instance.status()
              + ", error=" + instance.lastError());
    }
  }

  /**
   * Returns all durable {@link SagaDefinition}s owned by this orchestrator for registration in
   * {@link cc.ivera.alop.framework.saga.SagaRecoveryJob}.
   */
  public SagaDefinition[] recoveryDefinitions() {
    SagaDefinition reserveSubmitRecovery = SagaDefinition.of(
        SAGA_TYPE_RESERVE_SUBMIT,
        reserveFinanceStep(),
        new SagaDefinition.Step(
            STEP_SUBMIT_REFUND,
            2,
            ctx -> {
              ReserveSubmitPayload payload = fromJson(ctx.payloadJson(), ReserveSubmitPayload.class);
              if (refundOrderRepository != null
                  && refundOrderRepository
                      .findByTenantAndRefundNo(payload.tenantId(), payload.refundRequestId())
                      .filter(order -> payload.reservationId() != null
                          && payload.reservationId().equals(order.refundReservationId()))
                      .isPresent()) {
                return SagaStepResult.completed();
              }
              return SagaStepResult.compensate("ORPHANED_RESERVATION_AFTER_CRASH");
            },
            null));

    SagaDefinition settleOutcomeRecovery = SagaDefinition.of(
        SAGA_TYPE_SETTLE_OUTCOME,
        new SagaDefinition.Step(
            STEP_APPLY_OUTCOME,
            1,
            ctx -> {
              OutcomePayload payload = fromJson(ctx.payloadJson(), OutcomePayload.class);
              if (ProviderResultType.UNKNOWN.name().equalsIgnoreCase(payload.resultType())) {
                return SagaStepResult.unknown(
                    "Provider refund outcome UNKNOWN for refundNo=" + payload.refundNo()
                        + "; finance reservation kept");
              }
              return SagaStepResult.completed();
            },
            null),
        settleFinanceReservationStep());

    SagaDefinition cancelRecovery = SagaDefinition.of(
        SAGA_TYPE_CANCEL,
        new SagaDefinition.Step(STEP_CANCEL_REFUND, 1, ctx -> SagaStepResult.completed(), null),
        releaseCancelledFinanceReservationStep());

    return new SagaDefinition[] {reserveSubmitRecovery, settleOutcomeRecovery, cancelRecovery};
  }

  public Optional<SagaInstance> findSaga(long tenantId, String sagaType, String sagaKey) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, sagaType, sagaKey));
  }

  public static String outcomeSagaKey(String refundNo, ProviderResultType resultType) {
    return refundNo + ":" + resultType.name();
  }

  public static String cancelSagaKey(long refundOrderId) {
    return "cancel:" + refundOrderId;
  }

  private SagaDefinition.Step reserveFinanceStep() {
    return new SagaDefinition.Step(
        STEP_RESERVE_FINANCE,
        1,
        ctx -> {
          ReserveSubmitPayload payload = fromJson(ctx.payloadJson(), ReserveSubmitPayload.class);
          String reservationId = financePort.reserveRefundAmount(
              payload.tenantId(),
              payload.paymentOrderId(),
              new Money(payload.amount(), payload.currency()),
              payload.refundRequestId());
          return SagaStepResult.completedWithPayload(toJson(payload.withReservationId(reservationId)));
        },
        ctx -> {
          ReserveSubmitPayload payload = fromJson(ctx.payloadJson(), ReserveSubmitPayload.class);
          String reservationId = (payload.reservationId() != null && !payload.reservationId().isBlank())
              ? payload.reservationId()
              : payload.refundRequestId();
          financePort.releaseRefundReservation(payload.tenantId(), reservationId, "SUBMIT_REJECTED");
        });
  }

  private SagaDefinition.Step settleFinanceReservationStep() {
    return new SagaDefinition.Step(
        STEP_SETTLE_FINANCE,
        2,
        ctx -> {
          OutcomePayload payload = fromJson(ctx.payloadJson(), OutcomePayload.class);
          ProviderResultType resultType = ProviderResultType.valueOf(payload.resultType());
          if (resultType == ProviderResultType.UNKNOWN) {
            return SagaStepResult.unknown(
                "UNKNOWN outcome must never settle finance reservation for refundNo=" + payload.refundNo());
          }
          if (payload.reservationId() == null || payload.reservationId().isBlank()) {
            return SagaStepResult.completed();
          }
          if (resultType == ProviderResultType.SUCCESS) {
            financePort.confirmRefundReservation(
                payload.tenantId(), payload.reservationId(), payload.refundNo());
            return SagaStepResult.completed();
          }
          if (resultType == ProviderResultType.FAILED) {
            financePort.releaseRefundReservation(
                payload.tenantId(), payload.reservationId(), "PROVIDER_FAILED");
            return SagaStepResult.completed();
          }
          return SagaStepResult.unknown("Unsupported provider outcome: " + payload.resultType());
        },
        null);
  }

  private SagaDefinition.Step releaseCancelledFinanceReservationStep() {
    return new SagaDefinition.Step(
        STEP_RELEASE_FINANCE,
        2,
        ctx -> {
          CancelPayload payload = fromJson(ctx.payloadJson(), CancelPayload.class);
          if (payload.reservationId() != null && !payload.reservationId().isBlank()) {
            financePort.releaseRefundReservation(
                payload.tenantId(), payload.reservationId(), payload.reason());
          }
          return SagaStepResult.completed();
        },
        null);
  }

  private boolean applyOutcomeIdempotently(
      PaymentOrder paymentOrder,
      RefundOrder refundOrder,
      ProviderResultType resultType,
      Instant now) {
    if (resultType == ProviderResultType.SUCCESS && refundOrder.status() == RefundOrderStatus.SUCCESS) {
      return false;
    }
    if (resultType == ProviderResultType.FAILED && refundOrder.status() == RefundOrderStatus.FAILED) {
      return false;
    }
    return refundDomainService.applyProviderOutcome(paymentOrder, refundOrder, resultType, now);
  }

  private static String resolveReservationId(
      ReserveSubmitPayload payload, RefundOrder refundOrder) {
    if (payload.reservationId() != null && !payload.reservationId().isBlank()) {
      return payload.reservationId();
    }
    if (refundOrder != null && refundOrder.refundReservationId() != null
        && !refundOrder.refundReservationId().isBlank()) {
      return refundOrder.refundReservationId();
    }
    return payload.refundRequestId();
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable saga persistence error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize saga payload for " + type.getSimpleName(), ex);
    }
  }
}
