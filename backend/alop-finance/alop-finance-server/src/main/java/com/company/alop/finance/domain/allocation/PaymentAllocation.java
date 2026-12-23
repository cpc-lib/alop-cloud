package com.company.alop.finance.domain.allocation;

import com.company.alop.finance.api.enums.AllocationStatus;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;

public class PaymentAllocation {

  public long id;
  public long tenantId;
  public long collectionId;
  public long receivableId;
  public BigDecimal allocationAmount;
  public String allocationType;
  public Long operatorId;
  public Instant allocatedAt;
  public AllocationStatus status;

  public static PaymentAllocation create(
      long id, long tenantId, long collectionId, long receivableId, BigDecimal amount,
      String allocationType, long operatorId, Instant allocatedAt) {
    if (id <= 0 || tenantId <= 0 || collectionId <= 0 || receivableId <= 0 || operatorId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    PaymentAllocation a = new PaymentAllocation();
    a.id = id; a.tenantId = tenantId; a.collectionId = collectionId; a.receivableId = receivableId;
    a.allocationAmount = amount; a.allocationType = allocationType == null ? "MANUAL" : allocationType.trim().toUpperCase();
    a.operatorId = operatorId; a.allocatedAt = allocatedAt; a.status = AllocationStatus.POSTED;
    return a;
  }

  public void reverse() {
    if (status == AllocationStatus.REVERSED) {
      throw new BusinessException(FinanceErrors.DUPLICATE_OPERATION);
    }
    status = AllocationStatus.REVERSED;
  }
}
