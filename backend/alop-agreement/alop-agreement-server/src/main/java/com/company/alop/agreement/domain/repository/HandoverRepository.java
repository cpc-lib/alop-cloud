package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.handover.HandoverItem;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import java.util.List;
import java.util.Optional;

public interface HandoverRepository {

  void create(HandoverOrder order);

  void addItem(HandoverItem item);

  void save(HandoverOrder order);

  Optional<HandoverOrder> findById(long tenantId, long handoverId);

  List<HandoverOrder> listByAgreement(long tenantId, long agreementId);
}
