package com.company.alop.ownersettlement.application.saga;

import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import com.company.alop.ownersettlement.api.event.StatementApprovedEvent;
import com.company.alop.ownersettlement.application.command.ApproveOwnerStatementCommand;
import com.company.alop.ownersettlement.application.command.ConfirmApPayableCommand;
import com.company.alop.ownersettlement.domain.model.OwnerPayableLink;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import com.company.alop.ownersettlement.domain.policy.StatementApprovalPolicy;
import com.company.alop.ownersettlement.domain.repository.OwnerStatementRepository;
import com.company.alop.ownersettlement.domain.statement.OwnerStatement;
import com.company.alop.ownersettlement.infrastructure.client.ApPayableClient;
import com.company.alop.ownersettlement.infrastructure.integration.OwnerSettlementIntegrationTaskStore;
import com.company.alop.ownersettlement.infrastructure.mq.OwnerSettlementEventPublisher;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Coordinates the idempotent cross-context handoff from an approved {@link OwnerStatement}
 * to {@code OwnerPayable} creation in the AP domain (INV-OS-3, INV-OS-7).
 */
public final class StatementPayableSagaCoordinator {

  public static final String TASK_TYPE_CREATE_OWNER_PAYABLE = "CREATE_AP_OWNER_PAYABLE";

  private final OwnerStatementRepository statementRepository;
  private final ApPayableClient apPayableClient;
  private final OwnerSettlementIntegrationTaskStore taskStore;
  private final OwnerSettlementEventPublisher eventPublisher;
  private final StatementApprovalPolicy approvalPolicy = new StatementApprovalPolicy();
  private final Clock clock;

  public StatementPayableSagaCoordinator(
      OwnerStatementRepository statementRepository,
      ApPayableClient apPayableClient,
      OwnerSettlementIntegrationTaskStore taskStore,
      OwnerSettlementEventPublisher eventPublisher,
      Clock clock) {
    this.statementRepository = Objects.requireNonNull(statementRepository);
    this.apPayableClient = Objects.requireNonNull(apPayableClient);
    this.taskStore = Objects.requireNonNull(taskStore);
    this.eventPublisher = Objects.requireNonNull(eventPublisher);
    this.clock = Objects.requireNonNull(clock);
  }

  /**
   * Approves statement (optimistic version), records idempotent IntegrationTask,
   * emits {@code owner-settlement.statement.approved.v1}, and requests AP payable creation.
   * Duplicate calls with the same idempotencyKey return the already-linked result without
   * creating a second payable.
   */
  public OwnerStatement approveAndHandoffToAp(ApproveOwnerStatementCommand cmd, List<String> ruleSnapshots) {
    Instant now = clock.instant();
    String idempotencyKey = cmd.idempotencyKey() != null && !cmd.idempotencyKey().isBlank()
        ? cmd.idempotencyKey()
        : cmd.tenantId() + ":" + cmd.statementId() + ":" + cmd.expectedVersion();

    OwnerStatement statement = statementRepository.findById(cmd.tenantId(), cmd.statementId())
        .orElseThrow(() -> new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_STATEMENT_NOT_APPROVABLE, false, "Statement not found: " + cmd.statementId()));

    // Idempotent duplicate check: if the same key already succeeded, do not create another AP payable.
    var existingTask = taskStore.findByKey(idempotencyKey);
    if (existingTask.isPresent()
        && existingTask.get().status() == OwnerSettlementIntegrationTaskStore.TaskStatus.SUCCEEDED) {
      return statement;
    }

    statement.approve(cmd.expectedVersion(), cmd.reason(), now);
    approvalPolicy.assertEligibleForPayableCreation(statement);
    statementRepository.save(statement);

    taskStore.recordPending(idempotencyKey, statement.tenantId(), statement.id(), TASK_TYPE_CREATE_OWNER_PAYABLE, now);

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
        ruleSnapshots == null ? List.of() : List.copyOf(ruleSnapshots),
        idempotencyKey,
        now));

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
            idempotencyKey));

    taskStore.markSucceeded(idempotencyKey, apResponse.apPayableId(), now);
    statement.confirmApPayable(apResponse.apPayableId(), apResponse.status(), now);
    return statementRepository.save(statement);
  }

  /** Applies AP confirmation callback/event updating the statement payable link status. */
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
}
