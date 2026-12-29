package cc.ivera.alop.notification.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.notification.api.enums.FallbackPolicy;
import cc.ivera.alop.notification.api.enums.NotificationCategory;
import cc.ivera.alop.notification.api.enums.NotificationChannel;
import cc.ivera.alop.notification.domain.delivery.NotificationDeliveryStatus;
import cc.ivera.alop.notification.domain.policy.FallbackPolicyEvaluator;
import cc.ivera.alop.notification.domain.retry.RetryPolicy;
import cc.ivera.alop.notification.domain.specification.IntegrationTaskRequiredSpecification;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Saga coordinator for notification retry backoff, channel fallback, and IntegrationTask
 * escalation after a delivery attempt finishes through {@link DurableSagaExecutor}.
 *
 * <p>Uncertain ({@code UNKNOWN}) delivery outcomes always park in {@code MANUAL_INTERVENTION}
 * waiting for a provider receipt and NEVER trigger blind retries or channel fallbacks.
 */
public final class NotificationFallbackCoordinator {

  public static final String SAGA_TYPE = "notification.delivery_fallback";
  public static final String STEP_EXECUTE_PLAN = "evaluate_and_execute_fallback";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public enum NextActionType {
    NONE,
    WAIT_FOR_RECEIPT,
    SCHEDULE_RETRY,
    TRIGGER_FALLBACK,
    CREATE_INTEGRATION_TASK
  }

  public record CoordinationPlan(
      NextActionType action,
      NotificationChannel fallbackChannel,
      Duration retryDelay,
      String reasonCode) {}

  public interface FallbackActionPort {
    default void onTriggerFallback(long tenantId, String deliveryKey, NotificationChannel fallbackChannel, String reasonCode) {}
    default void onCreateIntegrationTask(long tenantId, String deliveryKey, String reasonCode) {}

    static FallbackActionPort noop() {
      return new FallbackActionPort() {};
    }
  }

  public record FallbackPayload(
      long tenantId,
      String deliveryKey,
      String fallbackPolicy,
      String category,
      String channel,
      String currentStatus,
      boolean resultUncertain,
      int retryCount,
      String reasonCode,
      String plannedAction,
      String plannedFallbackChannel) {

    FallbackPayload withPlan(CoordinationPlan plan) {
      return new FallbackPayload(
          tenantId, deliveryKey, fallbackPolicy, category, channel, currentStatus,
          resultUncertain, retryCount, reasonCode, plan.action().name(),
          plan.fallbackChannel() == null ? null : plan.fallbackChannel().name());
    }
  }

  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;
  private final FallbackActionPort actionPort;

  public NotificationFallbackCoordinator(
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor,
      FallbackActionPort actionPort) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
    this.actionPort = actionPort == null ? FallbackActionPort.noop() : actionPort;
  }

  public NotificationFallbackCoordinator(
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this(dataSource, sagaStore, sagaExecutor, FallbackActionPort.noop());
  }

  /**
   * Pure deterministic policy calculation for the next delivery action.
   */
  public CoordinationPlan planNextStep(
      FallbackPolicy fallbackPolicy,
      NotificationCategory category,
      NotificationChannel channel,
      NotificationDeliveryStatus currentStatus,
      boolean resultUncertain,
      int retryCount,
      String reasonCode) {
    Objects.requireNonNull(fallbackPolicy, "fallbackPolicy must not be null");
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(channel, "channel must not be null");
    Objects.requireNonNull(currentStatus, "currentStatus must not be null");

    if (resultUncertain) {
      return new CoordinationPlan(NextActionType.WAIT_FOR_RECEIPT, null, null, "RESULT_UNCERTAIN");
    }
    if (currentStatus == NotificationDeliveryStatus.SENT
        || currentStatus == NotificationDeliveryStatus.DELIVERED) {
      return new CoordinationPlan(NextActionType.NONE, null, null, "COMPLETED");
    }
    if (currentStatus == NotificationDeliveryStatus.RETRY_WAIT
        && RetryPolicy.canRetry(retryCount, reasonCode, false)) {
      return new CoordinationPlan(
          NextActionType.SCHEDULE_RETRY,
          null,
          RetryPolicy.nextBackoff(retryCount + 1),
          reasonCode);
    }
    Optional<NotificationChannel> fallback = FallbackPolicyEvaluator.nextFallbackChannel(
        fallbackPolicy, channel, currentStatus, false);
    if (fallback.isPresent()) {
      return new CoordinationPlan(
          NextActionType.TRIGGER_FALLBACK, fallback.get(), null, reasonCode);
    }
    if (IntegrationTaskRequiredSpecification.isSatisfiedBy(category, currentStatus, false)) {
      return new CoordinationPlan(
          NextActionType.CREATE_INTEGRATION_TASK, null, null, reasonCode);
    }
    return new CoordinationPlan(NextActionType.NONE, null, null, reasonCode);
  }

  /**
   * Durably records and executes the fallback/retry/escalation plan via {@link DurableSagaExecutor}.
   */
  public CoordinationPlan coordinateDelivery(
      long tenantId,
      String deliveryKey,
      FallbackPolicy fallbackPolicy,
      NotificationCategory category,
      NotificationChannel channel,
      NotificationDeliveryStatus currentStatus,
      boolean resultUncertain,
      int retryCount,
      String reasonCode) {
    if (tenantId <= 0 || deliveryKey == null || deliveryKey.isBlank()) {
      throw new IllegalArgumentException("tenantId and deliveryKey are required");
    }
    CoordinationPlan computed = planNextStep(
        fallbackPolicy, category, channel, currentStatus, resultUncertain, retryCount, reasonCode);
    AtomicReference<CoordinationPlan> planRef = new AtomicReference<>(computed);
    SagaDefinition definition = buildDefinition(planRef);
    FallbackPayload payload = new FallbackPayload(
        tenantId, deliveryKey.trim(), fallbackPolicy.name(), category.name(), channel.name(),
        currentStatus.name(), resultUncertain, retryCount, reasonCode,
        computed.action().name(),
        computed.fallbackChannel() == null ? null : computed.fallbackChannel().name());

    withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, deliveryKey.trim(), toJson(payload)));
    return planRef.get();
  }

  public Optional<SagaInstance> findSaga(long tenantId, String deliveryKey) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, deliveryKey));
  }

  public SagaDefinition recoveryDefinition() {
    return buildDefinition(new AtomicReference<>());
  }

  private SagaDefinition buildDefinition(AtomicReference<CoordinationPlan> planRef) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_EXECUTE_PLAN,
            1,
            ctx -> {
              FallbackPayload p = fromJson(ctx.payloadJson(), FallbackPayload.class);
              CoordinationPlan plan = planNextStep(
                  FallbackPolicy.valueOf(p.fallbackPolicy()),
                  NotificationCategory.valueOf(p.category()),
                  NotificationChannel.valueOf(p.channel()),
                  NotificationDeliveryStatus.valueOf(p.currentStatus()),
                  p.resultUncertain(),
                  p.retryCount(),
                  p.reasonCode());
              planRef.set(plan);
              String updatedPayload = toJson(p.withPlan(plan));
              return switch (plan.action()) {
                case WAIT_FOR_RECEIPT -> SagaStepResult.unknown(
                    "Delivery result uncertain (UNKNOWN); wait for provider receipt before retry or fallback");
                case SCHEDULE_RETRY -> SagaStepResult.retryableFailure(
                    plan.reasonCode() == null ? "RETRY_WAIT" : plan.reasonCode());
                case TRIGGER_FALLBACK -> {
                  actionPort.onTriggerFallback(
                      p.tenantId(), p.deliveryKey(), plan.fallbackChannel(), plan.reasonCode());
                  yield SagaStepResult.completedWithPayload(updatedPayload);
                }
                case CREATE_INTEGRATION_TASK -> {
                  actionPort.onCreateIntegrationTask(
                      p.tenantId(), p.deliveryKey(), plan.reasonCode());
                  yield SagaStepResult.unknown(
                      "Delivery exhausted; escalated to IntegrationTask: " + plan.reasonCode());
                }
                case NONE -> SagaStepResult.completedWithPayload(updatedPayload);
              };
            },
            null));
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable notification fallback saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize notification fallback payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize notification fallback payload", ex);
    }
  }
}
