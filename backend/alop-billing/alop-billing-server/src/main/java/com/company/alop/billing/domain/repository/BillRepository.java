package com.company.alop.billing.domain.repository;

import com.company.alop.billing.domain.bill.Bill;
import java.util.List;
import java.util.Optional;

public interface BillRepository {

  Optional<Bill> findById(long tenantId, long billId);

  Optional<Bill> findByBillNo(long tenantId, String billNo);

  List<Bill> listByCustomer(long tenantId, long customerId, String status);

  void save(Bill bill);

  boolean issueWithOptimisticLock(long tenantId, long billId, int expectedVersion);
}
