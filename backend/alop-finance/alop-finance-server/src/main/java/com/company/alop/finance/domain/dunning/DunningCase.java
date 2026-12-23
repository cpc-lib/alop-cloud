package com.company.alop.finance.domain.dunning;

import com.company.alop.finance.api.enums.DunningStatus;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public class DunningCase {

  public long id;
  public long tenantId;
  public long receivableId;
  public long customerId;
  public DunningStatus status;
  public int dunningLevel;
  public BigDecimal promisedAmount;
  public LocalDate promisedDate;
  public Long ownerUserId;
  public Instant nextActionAt;
  public int version;

  public static DunningCase open(long id, long tenantId, long receivableId, long customerId, Instant now) {
    if (id <= 0 || tenantId <= 0 || receivableId <= 0 || customerId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    DunningCase c = new DunningCase();
    c.id = id; c.tenantId = tenantId; c.receivableId = receivableId; c.customerId = customerId;
    c.status = DunningStatus.OPEN; c.dunningLevel = 1; c.nextActionAt = now; c.version = 0;
    return c;
  }

  public void startProgress(Long ownerUserId, Instant nextActionAt) {
    if (status != DunningStatus.OPEN) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    this.ownerUserId = ownerUserId;
    this.nextActionAt = nextActionAt;
    status = DunningStatus.IN_PROGRESS;
    version++;
  }

  public void recordPromise(BigDecimal amount, LocalDate date) {
    if (status == DunningStatus.CLOSED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (amount == null || amount.signum() <= 0 || date == null) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    promisedAmount = amount;
    promisedDate = date;
    status = DunningStatus.PROMISED;
    version++;
  }

  public void escalate() {
    if (status == DunningStatus.CLOSED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    dunningLevel++;
    status = DunningStatus.ESCALATED;
    version++;
  }

  public void close() {
    if (status == DunningStatus.CLOSED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    status = DunningStatus.CLOSED;
    version++;
  }
}
