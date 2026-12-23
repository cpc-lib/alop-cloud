package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.renewal.RenewalPriority;
import java.util.List;
import java.util.Optional;

public interface RenewalPriorityRepository {

  void create(RenewalPriority priority);

  void save(RenewalPriority priority);

  Optional<RenewalPriority> findById(long tenantId, long priorityId);

  List<RenewalPriority> listByAgreement(long tenantId, long agreementId);
}
