package cc.ivera.alop.integration.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.integration.api.enums.IntegrationTaskStatus;
import cc.ivera.alop.integration.domain.integrationtask.IntegrationTask;
import cc.ivera.alop.integration.domain.specification.RetryEligibilitySpecification;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable deterministic recovery saga for failed integration tasks via {@link DurableSagaExecutor}:
 * retries eligible tasks and escalates exhausted or non-retryable failures to
 * {@code WAITING_MANUAL}, parking the saga in {@code MANUAL_INTERVENTION} with alerting.
 */
public class IntegrationRecoverySaga {

    public static final String SAGA_TYPE = "integration.task_recovery";
    public static final String STEP_EVALUATE_RECOVERY = "evaluate_and_apply_recovery";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public enum RecoveryAction {
        RETRIED,
        ESCALATED_TO_MANUAL,
        NO_ACTION
    }

    public record IntegrationRecoveryPayload(
            long tenantId,
            long taskId,
            long operatorId,
            String statusBefore,
            int retryCountBefore,
            String errorCode,
            String errorMessage,
            String actionTaken) {

        IntegrationRecoveryPayload withAction(RecoveryAction action) {
            return new IntegrationRecoveryPayload(
                    tenantId, taskId, operatorId, statusBefore, retryCountBefore,
                    errorCode, errorMessage, action.name());
        }
    }

    private final RetryEligibilitySpecification retryEligibility;
    private final DataSource dataSource;
    private final SagaStore sagaStore;
    private final DurableSagaExecutor sagaExecutor;

    public IntegrationRecoverySaga(
            RetryEligibilitySpecification retryEligibility,
            DataSource dataSource,
            SagaStore sagaStore,
            DurableSagaExecutor sagaExecutor) {
        this.retryEligibility = Objects.requireNonNull(retryEligibility, "retryEligibility");
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
        this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
    }

    public RecoveryAction handleFailure(
            IntegrationTask task,
            long operatorId,
            String errorCode,
            String errorMessage,
            Instant now) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(now, "now");
        String sagaKey = recoverySagaKey(task.id(), task.status(), task.retryCount());
        AtomicReference<RecoveryAction> actionRef = new AtomicReference<>(RecoveryAction.NO_ACTION);
        SagaDefinition definition = SagaDefinition.of(
                SAGA_TYPE,
                new SagaDefinition.Step(
                        STEP_EVALUATE_RECOVERY,
                        1,
                        ctx -> {
                            IntegrationRecoveryPayload p =
                                    fromJson(ctx.payloadJson(), IntegrationRecoveryPayload.class);
                            if (retryEligibility.isSatisfiedBy(task)) {
                                task.retry(operatorId, now);
                                actionRef.set(RecoveryAction.RETRIED);
                                return SagaStepResult.completedWithPayload(
                                        toJson(p.withAction(RecoveryAction.RETRIED)));
                            }
                            if (task.status() == IntegrationTaskStatus.RETRYING) {
                                task.markManualRequired(errorCode, errorMessage, now);
                                actionRef.set(RecoveryAction.ESCALATED_TO_MANUAL);
                                return SagaStepResult.unknown(
                                        "Integration task " + task.id() + " escalated to WAITING_MANUAL: " + errorCode);
                            }
                            actionRef.set(RecoveryAction.NO_ACTION);
                            return SagaStepResult.completedWithPayload(
                                    toJson(p.withAction(RecoveryAction.NO_ACTION)));
                        },
                        null));

        IntegrationRecoveryPayload payload = new IntegrationRecoveryPayload(
                task.tenantId(), task.id(), operatorId, task.status().name(),
                task.retryCount(), errorCode, errorMessage, null);

        withConnection(conn -> sagaExecutor.advance(
                conn, definition, task.tenantId(), sagaKey, toJson(payload)));
        return actionRef.get();
    }

    public Optional<SagaInstance> findSaga(long tenantId, long taskId, IntegrationTaskStatus statusBefore, int retryCountBefore) {
        return withConnection(conn -> sagaStore.findByKey(
                conn, tenantId, SAGA_TYPE, recoverySagaKey(taskId, statusBefore, retryCountBefore)));
    }

    public SagaDefinition recoveryDefinition() {
        return SagaDefinition.of(
                SAGA_TYPE,
                new SagaDefinition.Step(
                        STEP_EVALUATE_RECOVERY,
                        1,
                        ctx -> SagaStepResult.unknown(
                                "Integration task recovery requires operator verification"),
                        null));
    }

    public static String recoverySagaKey(long taskId, IntegrationTaskStatus statusBefore, int retryCountBefore) {
        return "int-rec:" + taskId + ":" + statusBefore.name() + ":r" + retryCountBefore;
    }

    @FunctionalInterface
    private interface ConnectionWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private <T> T withConnection(ConnectionWork<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            return work.run(connection);
        } catch (SQLException ex) {
            throw new IllegalStateException("Durable integration recovery saga error: " + ex.getMessage(), ex);
        }
    }

    private static String toJson(Object value) {
        try {
            return OBJECT_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize integration recovery saga payload", ex);
        }
    }

    private static <T> T fromJson(String json, Class<T> type) {
        try {
            return OBJECT_MAPPER.readValue(json, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize integration recovery saga payload", ex);
        }
    }
}
