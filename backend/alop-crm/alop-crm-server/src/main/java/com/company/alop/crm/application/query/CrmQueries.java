package com.company.alop.crm.application.query;

import com.company.alop.crm.api.dto.Customer360Dto;
import com.company.alop.crm.api.dto.CustomerDto;
import com.company.alop.crm.api.dto.LeadDto;
import com.company.alop.crm.api.dto.OpportunityDto;
import com.company.alop.crm.api.dto.QuotationDto;
import com.company.alop.crm.api.dto.ViewingDto;
import java.util.List;

/** Read-side query contracts for CRM. */
public final class CrmQueries {

  private CrmQueries() {}

  public record GetLeadQuery(long tenantId, long leadId) {}

  public record ListLeadsByOwnerQuery(long tenantId, long ownerUserId) {}

  public record GetCustomerQuery(long tenantId, long customerId) {}

  public record Customer360Query(long tenantId, long customerId) {}

  public record ListOpportunitiesQuery(long tenantId, long customerId) {}

  public record GetOpportunityQuery(long tenantId, long opportunityId) {}

  public record ListViewingsQuery(long tenantId, long customerId) {}

  public record GetViewingQuery(long tenantId, long viewingId) {}

  public record ListQuotationsQuery(long tenantId, long customerId) {}

  public record GetQuotationQuery(long tenantId, long quotationId) {}

  public record ListOpenTasksQuery(long tenantId, long ownerUserId) {}

  public record CrmPipelineView(
      long tenantId,
      int leadCount,
      int activeCustomerCount,
      List<LeadDto> leads,
      List<CustomerDto> customers,
      List<OpportunityDto> opportunities,
      List<QuotationDto> quotations) {}
}
