package com.company.alop.finance.domain.service;

import com.company.alop.finance.domain.allocation.PaymentAllocation;
import com.company.alop.finance.domain.allocationreversal.AllocationReversal;
import com.company.alop.finance.domain.collection.CollectionRecord;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.finance.domain.policy.FinanceAllocationPolicy;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import com.company.alop.finance.domain.writeoff.WriteOffRequest;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Pure domain service coordinating finance aggregates without framework dependencies. */
public class FinanceDomainService {

  public Receivable createReceivableFromBill(
      long id, long tenantId, String receivableNo, long customerId, long agreementId, long billId,
      String chargeType, LocalDate dueDate, BigDecimal amount, Instant now) {
    return Receivable.create(id, tenantId, receivableNo, customerId, agreementId, billId,
        chargeType, dueDate, amount, now);
  }

  public PaymentAllocation allocate(
      long allocationId, CollectionRecord collection, Receivable receivable,
      BigDecimal amount, String currency, long operatorId, Instant now) {
    FinanceAllocationPolicy.validateAllocation(collection, receivable, amount, currency);
    if (collection.tenantId != receivable.tenantId) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    collection.allocate(amount);
    receivable.allocate(amount, now);
    return PaymentAllocation.create(allocationId, receivable.tenantId, collection.id, receivable.id,
        amount, "MANUAL", operatorId, now);
  }

  public AllocationReversal reverse(
      long reversalId, PaymentAllocation allocation, CollectionRecord collection,
      Receivable receivable, String reason, long operatorId, Instant now) {
    if (allocation == null || collection == null || receivable == null) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (allocation.tenantId != receivable.tenantId || allocation.tenantId != collection.tenantId) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    allocation.reverse();
    collection.reverseAllocation(allocation.allocationAmount);
    receivable.reverseAllocation(allocation.allocationAmount, now);
    return AllocationReversal.create(reversalId, allocation.tenantId, allocation.id,
        allocation.allocationAmount, reason, operatorId, now);
  }

  public WriteOffRequest writeOff(
      long requestId, Receivable receivable, String reason, long requestedBy, long approvedBy, Instant now) {
    if (receivable == null) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    WriteOffRequest request = WriteOffRequest.create(requestId, receivable.tenantId, receivable.id,
        receivable.outstandingAmount, reason, requestedBy, now);
    request.approve(approvedBy);
    request.applyTo(receivable, now);
    return request;
  }

  public SecurityDepositAccount settleDeposit(
      SecurityDepositAccount account, BigDecimal deductionTotal, boolean refundRemaining, Instant now) {
    if (account == null) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (account.status == com.company.alop.finance.api.enums.SecurityDepositStatus.REQUIRED
        || account.status == com.company.alop.finance.api.enums.SecurityDepositStatus.PARTIALLY_PAID) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    BigDecimal deduction = deductionTotal == null ? BigDecimal.ZERO : deductionTotal;
    if (deduction.signum() > 0) {
      account.deduct(deduction);
    }
    BigDecimal remaining = account.availableBalance;
    if (refundRemaining && remaining.signum() > 0) {
      account.startRefund(remaining);
      account.completeRefund(remaining);
    }
    if (account.availableBalance.signum() == 0 && account.reservedRefundAmount.signum() == 0
        && account.status == com.company.alop.finance.api.enums.SecurityDepositStatus.REFUNDED) {
      account.closeZeroBalance();
    }
    account.assertInvariant();
    return account;
  }
}
