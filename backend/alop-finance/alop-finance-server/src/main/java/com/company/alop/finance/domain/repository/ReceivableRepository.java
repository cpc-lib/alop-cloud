package com.company.alop.finance.domain.repository;

import com.company.alop.finance.domain.receivable.Receivable;
import java.util.List;
import java.util.Optional;

public interface ReceivableRepository {

  Optional<Receivable> findReceivable(long tenantId, long receivableId);

  List<Receivable> findReceivablesByCustomer(long tenantId, long customerId);

  void save(Receivable receivable);
}
