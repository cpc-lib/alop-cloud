package cc.ivera.alop.crm.domain.repository;

import cc.ivera.alop.crm.domain.activity.CrmActivity;
import java.util.List;

public interface ActivityRepository {

  void append(CrmActivity activity);

  List<CrmActivity> findByCustomer(long tenantId, long customerId);
}
