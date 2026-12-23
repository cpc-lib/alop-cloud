package com.company.alop.finance.domain.promisetopay;

import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public class PromiseToPay {

  public enum Status { ACTIVE, KEPT, BROKEN, CANCELLED }

  public long id;
  public long tenantId;
  public long dunningCaseId;
  public BigDecimal amount;
  public LocalDate promisedDate;
  public Status status;
  public Instant createdAt;

  public static PromiseToPay create(
      long id, long tenantId, long dunningCaseId, BigDecimal amount, LocalDate promisedDate, Instant now) {
    if (id <= 0 || tenantId <= 0 || dunningCaseId <= 0 || promisedDate == null) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    PromiseToPay p = new PromiseToPay();
    p.id = id; p.tenantId = tenantId; p.dunningCaseId = dunningCaseId;
    p.amount = amount; p.promisedDate = promisedDate; p.status = Status.ACTIVE; p.createdAt = now;
    return p;
  }

  public void markKept() {
    transition(Status.KEPT);
  }

  public void markBroken() {
    transition(Status.BROKEN);
  }

  public void cancel() {
    transition(Status.CANCELLED);
  }

  private void transition(Status target) {
    if (status != Status.ACTIVE) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    status = target;
  }
}
