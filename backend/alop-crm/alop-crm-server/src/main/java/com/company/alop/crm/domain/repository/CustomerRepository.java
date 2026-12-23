package com.company.alop.crm.domain.repository;

import com.company.alop.crm.domain.assignment.OwnershipHistory;
import com.company.alop.crm.domain.customer.Customer;
import com.company.alop.crm.domain.customer.CustomerMergeRecord;
import java.util.List;
import java.util.Optional;

public interface CustomerRepository {

  Optional<Customer> findCustomer(long tenantId, long customerId);

  Optional<Customer> findCustomerByNo(long tenantId, String customerNo);

  List<Customer> findCustomersByOwner(long tenantId, long ownerUserId);

  void save(Customer customer);

  void appendOwnershipHistory(OwnershipHistory history);

  List<OwnershipHistory> findOwnershipHistory(long tenantId, long customerId);

  void appendMergeRecord(CustomerMergeRecord record);

  List<CustomerMergeRecord> findMergeRecords(long tenantId, long sourceCustomerId);
}
