package com.company.alop.finance.domain.reconciliation;

import com.company.alop.finance.api.enums.ReconciliationStatus;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.time.LocalDate;

public class ReconciliationBatch {

  public long id;
  public long tenantId;
  public String batchNo;
  public String channel;
  public LocalDate statementDate;
  public ReconciliationStatus status;
  public long totalChannelCount;
  public long totalLocalCount;
  public long matchedCount;
  public long exceptionCount;
  public Instant startedAt;
  public Instant finishedAt;

  public static ReconciliationBatch start(
      long id, long tenantId, String batchNo, String channel, LocalDate statementDate, Instant now) {
    if (id <= 0 || tenantId <= 0 || statementDate == null) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (batchNo == null || batchNo.isBlank() || channel == null || channel.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    ReconciliationBatch b = new ReconciliationBatch();
    b.id = id; b.tenantId = tenantId; b.batchNo = batchNo.trim();
    b.channel = channel.trim().toUpperCase(); b.statementDate = statementDate;
    b.status = ReconciliationStatus.RUNNING; b.startedAt = now;
    return b;
  }

  public void complete(long totalChannel, long totalLocal, long matched, long exceptions, Instant now) {
    if (status != ReconciliationStatus.RUNNING) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (totalChannel < 0 || totalLocal < 0 || matched < 0 || exceptions < 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    this.totalChannelCount = totalChannel;
    this.totalLocalCount = totalLocal;
    this.matchedCount = matched;
    this.exceptionCount = exceptions;
    this.status = exceptions > 0 ? ReconciliationStatus.MISMATCHED : ReconciliationStatus.COMPLETED;
    this.finishedAt = now;
  }
}
