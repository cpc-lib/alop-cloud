package com.company.alop.finance.domain.adjustment;

import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;

/** Receivable adjustment request; approved adjustments append to the original receivable. */
public class ReceivableAdjustment {

  public enum Status { PENDING, APPROVED, REJECTED, APPLIED }

  public long id;
  public long tenantId;
  public long receivableId;
  public String adjustmentType;
  public BigDecimal amount;
  public String reason;
  public String workflowInstanceId;
  public Status status;
  public long createdBy;
  public Instant createdAt;

  public static ReceivableAdjustment create(
      long id, long tenantId, long receivableId, String adjustmentType, BigDecimal amount,
      String reason, long createdBy, Instant now) {
    if (id <= 0 || tenantId <= 0 || receivableId <= 0 || createdBy <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (adjustmentType == null || adjustmentType.isBlank() || reason == null || reason.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (amount == null || amount.signum() == 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    ReceivableAdjustment a = new ReceivableAdjustment();
    a.id = id; a.tenantId = tenantId; a.receivableId = receivableId;
    a.adjustmentType = adjustmentType.trim().toUpperCase(); a.amount = amount;
    a.reason = reason.trim(); a.status = Status.PENDING; a.createdBy = createdBy; a.createdAt = now;
    return a;
  }

  public void approve(String workflowInstanceId) {
    if (status != Status.PENDING) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    this.workflowInstanceId = workflowInstanceId;
    this.status = Status.APPROVED;
  }

  public void reject(String workflowInstanceId) {
    if (status != Status.PENDING) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    this.workflowInstanceId = workflowInstanceId;
    this.status = Status.REJECTED;
  }

  public void applyTo(Receivable receivable, Instant now) {
    if (status != Status.APPROVED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (receivable == null || receivable.tenantId != tenantId || receivable.id != receivableId) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    receivable.applyAdjustment(amount, now);
    status = Status.APPLIED;
  }
}
