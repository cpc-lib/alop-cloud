package com.company.alop.crm.domain.repository;

import com.company.alop.crm.domain.lead.Lead;
import java.util.List;
import java.util.Optional;

public interface LeadRepository {

  Optional<Lead> findLead(long tenantId, long leadId);

  Optional<Lead> findByLeadNo(long tenantId, String leadNo);

  List<Lead> findLeadsByOwner(long tenantId, long ownerUserId);

  void save(Lead lead);
}
