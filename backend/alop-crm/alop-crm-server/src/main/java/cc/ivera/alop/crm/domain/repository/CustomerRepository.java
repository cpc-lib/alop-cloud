package cc.ivera.alop.crm.domain.repository;

import cc.ivera.alop.crm.domain.assignment.OwnershipHistory;
import cc.ivera.alop.crm.domain.customer.Customer;
import cc.ivera.alop.crm.domain.customer.CustomerMergeRecord;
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
