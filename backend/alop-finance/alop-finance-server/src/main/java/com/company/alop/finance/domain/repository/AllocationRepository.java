package com.company.alop.finance.domain.repository;

import com.company.alop.finance.domain.allocation.PaymentAllocation;
import com.company.alop.finance.domain.allocationreversal.AllocationReversal;
import java.util.Optional;

public interface AllocationRepository {

  Optional<PaymentAllocation> findAllocation(long tenantId, long allocationId);

  void insert(PaymentAllocation allocation);

  void reverse(PaymentAllocation allocation, AllocationReversal reversal);
}
