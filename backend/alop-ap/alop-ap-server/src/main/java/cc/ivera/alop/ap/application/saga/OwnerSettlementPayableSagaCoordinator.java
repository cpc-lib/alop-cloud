package cc.ivera.alop.ap.application.saga;

import cc.ivera.alop.ap.application.command.ApCommandHandler;
import cc.ivera.alop.ap.application.command.ApCommands;
import cc.ivera.alop.ap.domain.model.ApDomainException;
import cc.ivera.alop.ap.domain.model.Money;
import cc.ivera.alop.ap.domain.payable.Payable;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Saga coordinator handling {@code owner-settlement.statement.approved.v1}:
 * creates an idempotent {@code OWNER_SETTLEMENT} payable in AP backed by {@link DurableSagaExecutor}.
 */
public class OwnerSettlementPayableSagaCoordinator {

  public static final String SAGA_TYPE = "ap.owner_settlement_payable";
  public static final String STEP_CREATE_PAYABLE = "create_owner_settlement_payable";
  public static final String SOURCE_TYPE_OWNER_SETTLEMENT = "OWNER_SETTLEMENT";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record Outcome(boolean created, Long payableId, String status) {}

  public record OwnerPayablePayload(
      long tenantId,
      long statementId,
      long ownerSupplierId,
      BigDecimal amount,
      String currency,
      String dueDate,
      String idempotencyKey,
      Long payableId,
      String outcomeStatus) {

    OwnerPayablePayload withResult(Long newPayableId, String newStatus) {
      return new OwnerPayablePayload(
          tenantId, statementId, ownerSupplierId, amount, currency, dueDate, idempotencyKey,
          newPayableId, newStatus);
    }
  }

  private final ApCommandHandler commandHandler;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public OwnerSettlementPayableSagaCoordinator(
      ApCommandHandler commandHandler,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.commandHandler = Objects.requireNonNull(commandHandler, "commandHandler must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public Outcome onStatementApproved(
      long tenantId,
      long statementId,
      long ownerSupplierId,
      Money approvedAmount,
      LocalDate dueDate,
      String idempotencyKey) {
    if (tenantId <= 0 || statementId <= 0 || ownerSupplierId <= 0) {
      throw new IllegalArgumentException("tenantId, statementId, and ownerSupplierId must be positive");
    }
    Objects.requireNonNull(approvedAmount, "approvedAmount must not be null");
    Objects.requireNonNull(dueDate, "dueDate must not be null");
    String sagaKey = (idempotencyKey == null || idempotencyKey.isBlank())
        ? "owner-stmt:" + statementId : idempotencyKey.trim();

    Optional<SagaInstance> existing = findSaga(tenantId, sagaKey);
    if (existing.isPresent() && existing.get().status().isTerminal()) {
      return new Outcome(false, null, "DUPLICATE_IGNORED");
    }

    AtomicReference<Outcome> outcomeRef = new AtomicReference<>();
    AtomicReference<ApDomainException> errRef = new AtomicReference<>();
    SagaDefinition definition = buildDefinition(outcomeRef, errRef);
    OwnerPayablePayload payload = new OwnerPayablePayload(
        tenantId, statementId, ownerSupplierId, approvedAmount.amount(), approvedAmount.currency(),
        dueDate.toString(), sagaKey, null, null);

    withConnection(conn -> sagaExecutor.advance(conn, definition, tenantId, sagaKey, toJson(payload)));
    if (errRef.get() != null) {
      throw errRef.get();
    }
    return outcomeRef.get() != null ? outcomeRef.get() : new Outcome(false, null, "DUPLICATE_IGNORED");
  }

  public Optional<SagaInstance> findSaga(long tenantId, String sagaKey) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, sagaKey));
  }

  public SagaDefinition recoveryDefinition() {
    return buildDefinition(new AtomicReference<>(), new AtomicReference<>());
  }

  private SagaDefinition buildDefinition(
      AtomicReference<Outcome> outcomeRef, AtomicReference<ApDomainException> errRef) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_CREATE_PAYABLE,
            1,
            ctx -> {
              OwnerPayablePayload p = fromJson(ctx.payloadJson(), OwnerPayablePayload.class);
              String payableNo = "AP-OS-" + p.statementId();
              try {
                Payable payable = commandHandler.createPayable(new ApCommands.CreatePayableCommand(
                    p.tenantId(),
                    payableNo,
                    p.ownerSupplierId(),
                    SOURCE_TYPE_OWNER_SETTLEMENT,
                    p.statementId(),
                    new Money(p.amount(), p.currency()),
                    LocalDate.parse(p.dueDate()),
                    p.idempotencyKey()));
                outcomeRef.set(new Outcome(true, payable.id(), "CREATED"));
                return SagaStepResult.completedWithPayload(toJson(p.withResult(payable.id(), "CREATED")));
              } catch (ApDomainException ex) {
                if ("AP_PAYABLE_ALREADY_CONSUMED".equals(ex.code())) {
                  outcomeRef.set(new Outcome(false, null, "DUPLICATE_IGNORED"));
                  return SagaStepResult.completedWithPayload(toJson(p.withResult(null, "DUPLICATE_IGNORED")));
                }
                errRef.set(ex);
                return SagaStepResult.compensate(ex.code());
              }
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
      throw new IllegalStateException("Durable AP owner settlement saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize owner settlement payable payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize owner settlement payable payload", ex);
    }
  }
}
