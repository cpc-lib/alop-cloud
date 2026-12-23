package com.company.alop.crm.domain.repository;

import com.company.alop.crm.domain.opportunity.Opportunity;
import com.company.alop.crm.domain.opportunity.OpportunityStageHistory;
import java.util.List;
import java.util.Optional;

public interface OpportunityRepository {

  Optional<Opportunity> findOpportunity(long tenantId, long opportunityId);

  List<Opportunity> findOpportunitiesByCustomer(long tenantId, long customerId);

  void save(Opportunity opportunity);

  void appendStageHistory(OpportunityStageHistory history);

  List<OpportunityStageHistory> findStageHistory(long tenantId, long opportunityId);
}
