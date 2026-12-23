package com.company.alop.operations.domain.repository;

import com.company.alop.operations.domain.customerissue.Complaint;
import java.util.List;
import java.util.Optional;

public interface ComplaintRepository {

  Optional<Complaint> findComplaint(long tenantId, long complaintId);

  List<Complaint> findComplaintsByCustomer(long tenantId, long customerId);

  void save(Complaint complaint);
}
