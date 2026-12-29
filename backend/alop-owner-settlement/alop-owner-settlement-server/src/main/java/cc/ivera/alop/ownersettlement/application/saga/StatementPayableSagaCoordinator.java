package cc.ivera.alop.ownersettlement.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.ownersettlement.api.enums.OwnerPayableStatus;
import cc.ivera.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import cc.ivera.alop.ownersettlement.api.event.StatementApprovedEvent;
import cc.ivera.alop.ownersettlement.application.command.ApproveOwnerStatementCommand;
import cc.ivera.alop.ownersettlement.application.command.ConfirmApPayableCommand;
import cc.ivera.alop.ownersettlement.domain.model.OwnerPayableLink;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import cc.ivera.alop.ownersettlement.domain.policy.StatementApprovalPolicy;
import cc.ivera.alop.ownersettlement.domain.repository.OwnerStatementRepository;
import cc.ivera.alop.ownersettlement.domain.statement.OwnerStatement;
import cc.ivera.alop.ownersettlement.infrastructure.client.ApPayableClient;
import cc.ivera.alop.ownersettlement.infrastructure.integration.OwnerSettlementIntegrationTaskStore;
import cc.ivera.alop.ownersettlement.infrastructure.mq.OwnerSettlementEventPublisher;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Saga coordinator for the cross-context handoff from an approved {@link OwnerStatement}
 * to {@code OwnerPayable} creation in AP (INV-OS-3, INV-OS-7).
 *
 * <p>Persists every step through {@link DurableSagaExecutor}:
 * <ol>
 *   <li>{@code approve_statement_and_publish}: approves statement & emits event.</li>
 *   <li>{@code create_ap_owner_payable}: calls AP idempotently and persists {@code apPayableId}.</li>
 *   <li>{@code confirm_statement_payable_link}: links AP payable ID onto the statement.</li>
 * </ol>
 */
public final class StatementPayableSagaCoordinator {

  public static final String SAGA_TYPE = "owner_settlement.statement_payable";
  public static final String STEP_APPROVE_STATEMENT = "approve_statement_and_publish";
  public static final String STEP_CREATE_AP_PAYABLE = "create_ap_owner_payable";
  public static final String STEP_CONFIRM_LINK = "confirm_statement_payable_link";
  public static final String TASK_TYPE_CREATE_OWNER_PAYABLE = "CREATE_AP_OWNER_PAYABLE";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record StatementPayablePayload(
      long tenantId,
      long statementId,
      int expectedVersion,
      String reason,
      String idempotencyKey,
      List<String> ruleSnapshots,
      Long apPayableId,
      String apPayableStatus) {

    StatementPayablePayload withApPayable(long newApPayableId, String newStatus) {
      return new StatementPayablePayload(
          tenantId, statementId, expectedVersion, reason, idempotencyKey, ruleSnapshots,
          newApPayableId, newStatus);
    }
  }

  private final OwnerStatementRepository statementRepository;
  private final ApPayableClient apPayableClient;
  private final OwnerSettlementIntegrationTaskStore taskStore;
  private final OwnerSettlementEventPublisher eventPublisher;
  private final StatementApprovalPolicy approvalPolicy = new StatementApprovalPolicy();
  private final Clock clock;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public StatementPayableSagaCoordinator(
      OwnerStatementRepository statementRepository,
      ApPayableClient apPayableClient,
      OwnerSettlementIntegrationTaskStore taskStore,
      OwnerSettlementEventPublisher eventPublisher,
      Clock clock,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.statementRepository = Objects.requireNonNull(statementRepository);
    this.apPayableClient = Objects.requireNonNull(apPayableClient);
    this.taskStore = Objects.requireNonNull(taskStore);
    this.eventPublisher = Objects.requireNonNull(eventPublisher);
    this.clock = Objects.requireNonNull(clock);
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public OwnerStatement approveAndHandoffToAp(ApproveOwnerStatementCommand cmd, List<String> ruleSnapshots) {
    String idempotencyKey = cmd.idempotencyKey() != null && !cmd.idempotencyKey().isBlank()
        ? cmd.idempotencyKey()
        : cmd.tenantId() + ":" + cmd.statementId() + ":" + cmd.expectedVersion();

    OwnerStatement statement = statementRepository.findById(cmd.tenantId(), cmd.statementId())
        .orElseThrow(() -> new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_STATEMENT_NOT_APPROVABLE, false, "Statement not found: " + cmd.statementId()));

    var existingTask = taskStore.findByKey(idempotencyKey);
    if (existingTask.isPresent()
        && existingTask.get().status() == OwnerSettlementIntegrationTaskStore.TaskStatus.SUCCEEDED) {
      return statement;
    }

    AtomicReference<OwnerSettlementDomainException> domainErr = new AtomicReference<>();
    SagaDefinition definition = buildDefinition(domainErr);
    StatementPayablePayload payload = new StatementPayablePayload(
        cmd.tenantId(),
        cmd.statementId(),
        cmd.expectedVersion(),
        cmd.reason(),
        idempotencyKey,
        ruleSnapshots == null ? List.of() : List.copyOf(ruleSnapshots),
        null,
        null);

    withConnection(conn -> sagaExecutor.advance(
        conn, definition, cmd.tenantId(), idempotencyKey, toJson(payload)));

    if (domainErr.get() != null) {
      throw domainErr.get();
    }
    return statementRepository.findById(cmd.tenantId(), cmd.statementId()).orElse(statement);
  }

  public OwnerStatement confirmPayable(ConfirmApPayableCommand cmd) {
    Instant now = clock.instant();
    OwnerStatement statement = statementRepository.findById(cmd.tenantId(), cmd.statementId())
        .orElseThrow(() -> new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_STATEMENT_NOT_APPROVABLE, false, "Statement not found: " + cmd.statementId()));
    statement.confirmApPayable(
        cmd.apPayableId(),
        cmd.payableStatus() == null ? OwnerPayableStatus.CREATED : cmd.payableStatus(),
        now);
    return statementRepository.save(statement);
  }

  public Optional<SagaInstance> findSaga(long tenantId, String idempotencyKey) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, idempotencyKey));
  }

  public SagaDefinition recoveryDefinition() {
    return buildDefinition(new AtomicReference<>());
  }

  private SagaDefinition buildDefinition(AtomicReference<OwnerSettlementDomainException> domainErr) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_APPROVE_STATEMENT,
            1,
            ctx -> {
              StatementPayablePayload p = fromJson(ctx.payloadJson(), StatementPayablePayload.class);
              Instant now = clock.instant();
              try {
                OwnerStatement statement = statementRepository.findById(p.tenantId(), p.statementId())
                    .orElseThrow(() -> new OwnerSettlementDomainException(
                        OwnerSettlementErrors.OS_STATEMENT_NOT_APPROVABLE, false,
                        "Statement not found: " + p.statementId()));
                if (statement.status() != OwnerSettlementStatus.APPROVED
                    && statement.status() != OwnerSettlementStatus.PAYABLE_CREATED) {
                  statement.approve(p.expectedVersion(), p.reason(), now);
                  approvalPolicy.assertEligibleForPayableCreation(statement);
                  statementRepository.save(statement);
                }
                taskStore.recordPending(
                    p.idempotencyKey(), statement.tenantId(), statement.id(),
                    TASK_TYPE_CREATE_OWNER_PAYABLE, now);
                eventPublisher.publishStatementApproved(new StatementApprovedEvent(
                    UUID.randomUUID().toString(),
                    StatementApprovedEvent.EVENT_TYPE,
                    statement.tenantId(),
                    statement.id(),
                    statement.ownerId(),
                    statement.periodStart(),
                    statement.periodEnd(),
                    statement.totalPayableAmount().value(),
                    statement.currency(),
                    statement.batchIds(),
                    p.ruleSnapshots() == null ? List.of() : p.ruleSnapshots(),
                    p.idempotencyKey(),
                    now));
                return SagaStepResult.completed();
              } catch (OwnerSettlementDomainException ex) {
                domainErr.set(ex);
                return SagaStepResult.compensate(ex.errorCode());
              }
            },
            ctx -> {
              StatementPayablePayload p = fromJson(ctx.payloadJson(), StatementPayablePayload.class);
              taskStore.markFailed(p.idempotencyKey(), clock.instant());
            }),
        new SagaDefinition.Step(
            STEP_CREATE_AP_PAYABLE,
            2,
            ctx -> {
              StatementPayablePayload p = fromJson(ctx.payloadJson(), StatementPayablePayload.class);
              OwnerStatement statement = statementRepository.findById(p.tenantId(), p.statementId())
                  .orElseThrow(() -> new OwnerSettlementDomainException(
                      OwnerSettlementErrors.OS_STATEMENT_NOT_APPROVABLE, false,
                      "Statement not found: " + p.statementId()));
              ApPayableClient.CreateOwnerPayableResponse apResponse = apPayableClient.createOwnerPayable(
                  new ApPayableClient.CreateOwnerPayableRequest(
                      statement.tenantId(),
                      OwnerPayableLink.AP_SOURCE_TYPE,
                      Long.toString(statement.id()),
                      statement.ownerId(),
                      statement.periodStart(),
                      statement.periodEnd(),
                      statement.totalPayableAmount().value(),
                      statement.currency(),
                      p.idempotencyKey()));
              if (apResponse == null || apResponse.apPayableId() <= 0L) {
                return SagaStepResult.unknown("AP payable response missing apPayableId");
              }
              String status = apResponse.status() == null
                  ? OwnerPayableStatus.CREATED.name() : apResponse.status().name();
              return SagaStepResult.completedWithPayload(
                  toJson(p.withApPayable(apResponse.apPayableId(), status)));
            },
            null),
        new SagaDefinition.Step(
            STEP_CONFIRM_LINK,
            3,
            ctx -> {
              StatementPayablePayload p = fromJson(ctx.payloadJson(), StatementPayablePayload.class);
              Instant now = clock.instant();
              OwnerStatement statement = statementRepository.findById(p.tenantId(), p.statementId())
                  .orElseThrow(() -> new OwnerSettlementDomainException(
                      OwnerSettlementErrors.OS_STATEMENT_NOT_APPROVABLE, false,
                      "Statement not found: " + p.statementId()));
              OwnerPayableStatus payableStatus = p.apPayableStatus() == null
                  ? OwnerPayableStatus.CREATED : OwnerPayableStatus.valueOf(p.apPayableStatus());
              taskStore.markSucceeded(p.idempotencyKey(), p.apPayableId(), now);
              statement.confirmApPayable(p.apPayableId(), payableStatus, now);
              statementRepository.save(statement);
              return SagaStepResult.completed();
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
      throw new IllegalStateException("Durable owner settlement saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize owner settlement saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize owner settlement saga payload", ex);
    }
  }
}
