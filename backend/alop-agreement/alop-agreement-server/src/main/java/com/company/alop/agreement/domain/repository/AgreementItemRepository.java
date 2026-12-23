package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.item.AgreementItem;
import java.util.List;
import java.util.Optional;

public interface AgreementItemRepository {

  void create(AgreementItem item);

  void save(AgreementItem item);

  List<AgreementItem> listByAgreement(long tenantId, long agreementId);

  Optional<AgreementItem> findById(long tenantId, long itemId);
}
