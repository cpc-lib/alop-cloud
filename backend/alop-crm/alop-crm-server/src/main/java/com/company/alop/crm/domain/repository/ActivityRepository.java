package com.company.alop.crm.domain.repository;

import com.company.alop.crm.domain.activity.CrmActivity;
import java.util.List;

public interface ActivityRepository {

  void append(CrmActivity activity);

  List<CrmActivity> findByCustomer(long tenantId, long customerId);
}
