package com.company.alop.crm.application.query;

import com.company.alop.crm.api.dto.Customer360Dto;
import com.company.alop.crm.api.dto.CustomerDto;
import com.company.alop.crm.api.dto.LeadDto;
import com.company.alop.crm.api.dto.OpportunityDto;
import com.company.alop.crm.api.dto.QuotationDto;
import com.company.alop.crm.api.dto.ViewingDto;
import com.company.alop.crm.application.assembler.CrmAssembler;
import com.company.alop.crm.domain.customer.Customer;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.crm.domain.repository.CustomerRepository;
import com.company.alop.crm.domain.repository.LeadRepository;
import com.company.alop.crm.domain.repository.OpportunityRepository;
import com.company.alop.crm.domain.repository.QuotationRepository;
import com.company.alop.crm.domain.repository.ViewingRepository;
import com.company.alop.framework.common.error.BusinessException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Tenant-scoped CRM read handler. */
public class CrmQueryHandler {

  private final LeadRepository leads;
  private final CustomerRepository customers;
  private final OpportunityRepository opportunities;
  private final ViewingRepository viewings;
  private final QuotationRepository quotations;

  public CrmQueryHandler(
      LeadRepository leads, CustomerRepository customers, OpportunityRepository opportunities,
      ViewingRepository viewings, QuotationRepository quotations) {
    this.leads = Objects.requireNonNull(leads, "leads must not be null");
    this.customers = Objects.requireNonNull(customers, "customers must not be null");
    this.opportunities = Objects.requireNonNull(opportunities, "opportunities must not be null");
    this.viewings = Objects.requireNonNull(viewings, "viewings must not be null");
    this.quotations = Objects.requireNonNull(quotations, "quotations must not be null");
  }

  public Optional<LeadDto> getLead(CrmQueries.GetLeadQuery query) {
    return leads.findLead(query.tenantId(), query.leadId()).map(CrmAssembler::toDto);
  }

  public List<LeadDto> listLeadsByOwner(CrmQueries.ListLeadsByOwnerQuery query) {
    return leads.findLeadsByOwner(query.tenantId(), query.ownerUserId()).stream()
        .map(CrmAssembler::toDto).toList();
  }

  public Optional<CustomerDto> getCustomer(CrmQueries.GetCustomerQuery query) {
    return customers.findCustomer(query.tenantId(), query.customerId()).map(CrmAssembler::toDto);
  }

  public Customer360Dto getCustomer360(CrmQueries.Customer360Query query) {
    Customer customer = customers.findCustomer(query.tenantId(), query.customerId())
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    return CrmAssembler.toCustomer360(
        customer,
        opportunities.findOpportunitiesByCustomer(query.tenantId(), query.customerId()),
        viewings.findViewingsByCustomer(query.tenantId(), query.customerId()),
        quotations.findQuotationsByCustomer(query.tenantId(), query.customerId()));
  }

  public List<OpportunityDto> listOpportunities(CrmQueries.ListOpportunitiesQuery query) {
    return opportunities.findOpportunitiesByCustomer(query.tenantId(), query.customerId()).stream()
        .map(CrmAssembler::toDto).toList();
  }

  public Optional<OpportunityDto> getOpportunity(CrmQueries.GetOpportunityQuery query) {
    return opportunities.findOpportunity(query.tenantId(), query.opportunityId())
        .map(CrmAssembler::toDto);
  }

  public List<ViewingDto> listViewings(CrmQueries.ListViewingsQuery query) {
    return viewings.findViewingsByCustomer(query.tenantId(), query.customerId()).stream()
        .map(CrmAssembler::toDto).toList();
  }

  public Optional<ViewingDto> getViewing(CrmQueries.GetViewingQuery query) {
    return viewings.findViewing(query.tenantId(), query.viewingId()).map(CrmAssembler::toDto);
  }

  public List<QuotationDto> listQuotations(CrmQueries.ListQuotationsQuery query) {
    return quotations.findQuotationsByCustomer(query.tenantId(), query.customerId()).stream()
        .map(CrmAssembler::toDto).toList();
  }

  public Optional<QuotationDto> getQuotation(CrmQueries.GetQuotationQuery query) {
    return quotations.findQuotation(query.tenantId(), query.quotationId())
        .map(CrmAssembler::toDto);
  }
}
