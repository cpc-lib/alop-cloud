package com.company.alop.workflow.domain.repository;

import com.company.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import java.util.Optional;

/** Repository port for {@link BusinessProcessLink} aggregates. */
public interface BusinessProcessLinkRepository {

    BusinessProcessLink save(BusinessProcessLink link);

    Optional<BusinessProcessLink> findById(long tenantId, long id);

    Optional<BusinessProcessLink> findByInstanceId(long tenantId, String instanceId);

    Optional<BusinessProcessLink> findByBusiness(long tenantId, String businessType, long businessId);
}
