package cc.ivera.alop.crm.domain.repository;

import cc.ivera.alop.crm.domain.opportunity.Opportunity;
import cc.ivera.alop.crm.domain.opportunity.OpportunityStageHistory;
import java.util.List;
import java.util.Optional;

public interface OpportunityRepository {

  Optional<Opportunity> findOpportunity(long tenantId, long opportunityId);

  List<Opportunity> findOpportunitiesByCustomer(long tenantId, long customerId);

  void save(Opportunity opportunity);

  void appendStageHistory(OpportunityStageHistory history);

  List<OpportunityStageHistory> findStageHistory(long tenantId, long opportunityId);
}
