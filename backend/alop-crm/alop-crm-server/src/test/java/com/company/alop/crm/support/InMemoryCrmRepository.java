package com.company.alop.crm.support;

import com.company.alop.crm.domain.activity.CrmActivity;
import com.company.alop.crm.domain.assignment.OwnershipHistory;
import com.company.alop.crm.domain.customer.Customer;
import com.company.alop.crm.domain.customer.CustomerMergeRecord;
import com.company.alop.crm.domain.lead.Lead;
import com.company.alop.crm.domain.opportunity.Opportunity;
import com.company.alop.crm.domain.opportunity.OpportunityStageHistory;
import com.company.alop.crm.domain.quotation.Quotation;
import com.company.alop.crm.domain.repository.ActivityRepository;
import com.company.alop.crm.domain.repository.CustomerRepository;
import com.company.alop.crm.domain.repository.LeadRepository;
import com.company.alop.crm.domain.repository.OpportunityRepository;
import com.company.alop.crm.domain.repository.QuotationRepository;
import com.company.alop.crm.domain.repository.TaskRepository;
import com.company.alop.crm.domain.repository.ViewingRepository;
import com.company.alop.crm.domain.task.CrmTask;
import com.company.alop.crm.domain.viewing.Viewing;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Shared in-memory repository fixture for CRM tests. */
public class InMemoryCrmRepository implements LeadRepository, CustomerRepository,
    OpportunityRepository, ViewingRepository, QuotationRepository, ActivityRepository,
    TaskRepository {

  public final Map<String, Lead> leads = new HashMap<>();
  public final Map<String, Customer> customers = new HashMap<>();
  public final Map<String, Opportunity> opportunities = new HashMap<>();
  public final Map<String, Viewing> viewings = new HashMap<>();
  public final Map<String, Quotation> quotations = new HashMap<>();
  public final Map<String, CrmTask> tasks = new HashMap<>();
  public final List<OwnershipHistory> ownershipHistories = new ArrayList<>();
  public final List<CustomerMergeRecord> mergeRecords = new ArrayList<>();
  public final List<OpportunityStageHistory> stageHistories = new ArrayList<>();
  public final List<CrmActivity> activities = new ArrayList<>();

  private static String key(long tenantId, long id) {
    return tenantId + ":" + id;
  }

  @Override
  public Optional<Lead> findLead(long tenantId, long leadId) {
    return Optional.ofNullable(leads.get(key(tenantId, leadId)));
  }

  @Override
  public Optional<Lead> findByLeadNo(long tenantId, String leadNo) {
    return leads.values().stream()
        .filter(l -> l.tenantId == tenantId && l.leadNo.equals(leadNo)).findFirst();
  }

  @Override
  public List<Lead> findLeadsByOwner(long tenantId, long ownerUserId) {
    return leads.values().stream()
        .filter(l -> l.tenantId == tenantId && l.ownerUserId != null && l.ownerUserId == ownerUserId)
        .toList();
  }

  @Override
  public void save(Lead lead) {
    leads.put(key(lead.tenantId, lead.id), lead);
  }

  @Override
  public Optional<Customer> findCustomer(long tenantId, long customerId) {
    return Optional.ofNullable(customers.get(key(tenantId, customerId)));
  }

  @Override
  public Optional<Customer> findCustomerByNo(long tenantId, String customerNo) {
    return customers.values().stream()
        .filter(c -> c.tenantId == tenantId && c.customerNo.equals(customerNo)).findFirst();
  }

  @Override
  public List<Customer> findCustomersByOwner(long tenantId, long ownerUserId) {
    return customers.values().stream()
        .filter(c -> c.tenantId == tenantId && c.ownerUserId != null && c.ownerUserId == ownerUserId)
        .toList();
  }

  @Override
  public void save(Customer customer) {
    customers.put(key(customer.tenantId, customer.id), customer);
  }

  @Override
  public void appendOwnershipHistory(OwnershipHistory history) {
    ownershipHistories.add(history);
  }

  @Override
  public List<OwnershipHistory> findOwnershipHistory(long tenantId, long customerId) {
    return ownershipHistories.stream()
        .filter(h -> h.tenantId() == tenantId && h.customerId() == customerId).toList();
  }

  @Override
  public void appendMergeRecord(CustomerMergeRecord record) {
    mergeRecords.add(record);
  }

  @Override
  public List<CustomerMergeRecord> findMergeRecords(long tenantId, long sourceCustomerId) {
    return mergeRecords.stream()
        .filter(r -> r.tenantId() == tenantId && r.sourceCustomerId() == sourceCustomerId).toList();
  }

  @Override
  public Optional<Opportunity> findOpportunity(long tenantId, long opportunityId) {
    return Optional.ofNullable(opportunities.get(key(tenantId, opportunityId)));
  }

  @Override
  public List<Opportunity> findOpportunitiesByCustomer(long tenantId, long customerId) {
    return opportunities.values().stream()
        .filter(o -> o.tenantId == tenantId && o.customerId == customerId).toList();
  }

  @Override
  public void save(Opportunity opportunity) {
    opportunities.put(key(opportunity.tenantId, opportunity.id), opportunity);
  }

  @Override
  public void appendStageHistory(OpportunityStageHistory history) {
    stageHistories.add(history);
  }

  @Override
  public List<OpportunityStageHistory> findStageHistory(long tenantId, long opportunityId) {
    return stageHistories.stream()
        .filter(h -> h.tenantId() == tenantId && h.opportunityId() == opportunityId).toList();
  }

  @Override
  public Optional<Viewing> findViewing(long tenantId, long viewingId) {
    return Optional.ofNullable(viewings.get(key(tenantId, viewingId)));
  }

  @Override
  public List<Viewing> findViewingsByCustomer(long tenantId, long customerId) {
    return viewings.values().stream()
        .filter(v -> v.tenantId == tenantId && v.customerId == customerId).toList();
  }

  @Override
  public void save(Viewing viewing) {
    viewings.put(key(viewing.tenantId, viewing.id), viewing);
  }

  @Override
  public Optional<Quotation> findQuotation(long tenantId, long quotationId) {
    return Optional.ofNullable(quotations.get(key(tenantId, quotationId)));
  }

  @Override
  public List<Quotation> findQuotationsByCustomer(long tenantId, long customerId) {
    return quotations.values().stream()
        .filter(q -> q.tenantId == tenantId && q.customerId == customerId).toList();
  }

  @Override
  public List<Quotation> findQuotationsByOpportunity(long tenantId, long opportunityId) {
    return quotations.values().stream()
        .filter(q -> q.tenantId == tenantId && q.opportunityId == opportunityId).toList();
  }

  @Override
  public void save(Quotation quotation) {
    quotations.put(key(quotation.tenantId, quotation.id), quotation);
  }

  @Override
  public void append(CrmActivity activity) {
    activities.add(activity);
  }

  @Override
  public List<CrmActivity> findByCustomer(long tenantId, long customerId) {
    return activities.stream()
        .filter(a -> a.tenantId == tenantId && a.customerId == customerId).toList();
  }

  @Override
  public Optional<CrmTask> findTask(long tenantId, long taskId) {
    return Optional.ofNullable(tasks.get(key(tenantId, taskId)));
  }

  @Override
  public List<CrmTask> findOpenTasksByOwner(long tenantId, long ownerUserId) {
    return tasks.values().stream()
        .filter(t -> t.tenantId == tenantId && t.ownerUserId == ownerUserId
            && "OPEN".equals(t.status))
        .toList();
  }

  @Override
  public void save(CrmTask task) {
    tasks.put(key(task.tenantId, task.id), task);
  }
}
