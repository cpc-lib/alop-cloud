package com.company.alop.finance.domain.writeoff;

import com.company.alop.finance.api.enums.WriteOffStatus;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;

public class WriteOffRequest {

  public long id;
  public long tenantId;
  public long receivableId;
  public BigDecimal amount;
  public String reason;
  public WriteOffStatus status;
  public long requestedBy;
  public long approvedBy;
  public Instant createdAt;
  public Instant appliedAt;

  public static WriteOffRequest create(
      long id, long tenantId, long receivableId, BigDecimal amount, String reason,
      long requestedBy, Instant now) {
    if (id <= 0 || tenantId <= 0 || receivableId <= 0 || requestedBy <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    if (reason == null || reason.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    WriteOffRequest r = new WriteOffRequest();
    r.id = id; r.tenantId = tenantId; r.receivableId = receivableId; r.amount = amount;
    r.reason = reason.trim(); r.status = WriteOffStatus.PENDING; r.requestedBy = requestedBy;
    r.createdAt = now;
    return r;
  }

  public void approve(long approverId) {
    if (status != WriteOffStatus.PENDING) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (approverId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    approvedBy = approverId;
    status = WriteOffStatus.APPROVED;
  }

  public void reject(long approverId) {
    if (status != WriteOffStatus.PENDING) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    approvedBy = approverId;
    status = WriteOffStatus.REJECTED;
  }

  public void applyTo(Receivable receivable, Instant now) {
    if (status != WriteOffStatus.APPROVED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (receivable == null || receivable.tenantId != tenantId || receivable.id != receivableId) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (receivable.outstandingAmount.compareTo(amount) != 0) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    receivable.writeOff(now);
    status = WriteOffStatus.APPLIED;
    appliedAt = now;
  }
}
