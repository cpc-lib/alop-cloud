package com.company.alop.agreement.api.client;

import com.company.alop.agreement.api.dto.AgreementView;
import com.company.alop.agreement.api.dto.HandoverDto;
import java.util.List;
import java.util.Optional;

/** Published read contract for other bounded contexts (no cross-domain DB access). */
public interface AgreementClient {

  Optional<AgreementView> findById(long tenantId, long agreementId);

  List<AgreementView> listByCustomer(long tenantId, long customerId);

  Optional<HandoverDto> findHandover(long tenantId, long handoverId);
}
