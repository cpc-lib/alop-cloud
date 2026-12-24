package com.company.alop.ap.application.saga;

import com.company.alop.ap.application.command.ApCommandHandler;
import com.company.alop.ap.application.command.ApCommands;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.payable.Payable;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Saga coordinator handling {@code owner-settlement.statement.approved.v1}:
 * creates an idempotent {@code OWNER_SETTLEMENT} payable in AP so owners are never paid directly.
 */
public class OwnerSettlementPayableSagaCoordinator {
  public static final String SOURCE_TYPE_OWNER_SETTLEMENT = "OWNER_SETTLEMENT";

  private final ApCommandHandler commandHandler;

  public OwnerSettlementPayableSagaCoordinator(ApCommandHandler commandHandler) {
    this.commandHandler = Objects.requireNonNull(commandHandler, "commandHandler must not be null");
  }

  public record Outcome(boolean created, Long payableId, String status) {}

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
    String payableNo = "AP-OS-" + statementId;
    try {
      Payable payable = commandHandler.createPayable(new ApCommands.CreatePayableCommand(
          tenantId,
          payableNo,
          ownerSupplierId,
          SOURCE_TYPE_OWNER_SETTLEMENT,
          statementId,
          approvedAmount,
          dueDate,
          idempotencyKey));
      return new Outcome(true, payable.id(), "CREATED");
    } catch (ApDomainException ex) {
      if ("AP_PAYABLE_ALREADY_CONSUMED".equals(ex.code())) {
        return new Outcome(false, null, "DUPLICATE_IGNORED");
      }
      throw ex;
    }
  }
}
