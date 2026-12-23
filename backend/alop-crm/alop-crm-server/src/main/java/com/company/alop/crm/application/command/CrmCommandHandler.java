package com.company.alop.crm.application.command;

import com.company.alop.crm.api.dto.CustomerDto;
import com.company.alop.crm.api.dto.LeadDto;
import com.company.alop.crm.api.dto.OpportunityDto;
import com.company.alop.crm.api.dto.QuotationDto;
import com.company.alop.crm.api.dto.ViewingDto;
import com.company.alop.crm.application.assembler.CrmAssembler;
import com.company.alop.crm.domain.activity.CrmActivity;
import com.company.alop.crm.domain.assignment.LeadAssignmentPolicy;
import com.company.alop.crm.domain.assignment.OwnershipHistory;
import com.company.alop.crm.domain.customer.Customer;
import com.company.alop.crm.domain.customer.CustomerMergeRecord;
import com.company.alop.crm.domain.event.CustomerCreatedEvent;
import com.company.alop.crm.domain.event.DomainEvent;
import com.company.alop.crm.domain.event.LeadCreatedEvent;
import com.company.alop.crm.domain.event.OpportunityStageChangedEvent;
import com.company.alop.crm.domain.event.QuotationAcceptedEvent;
import com.company.alop.crm.domain.event.QuotationExpiredEvent;
import com.company.alop.crm.domain.event.QuotationSentEvent;
import com.company.alop.crm.domain.event.ViewingCompletedEvent;
import com.company.alop.crm.domain.lead.Lead;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.crm.domain.opportunity.Opportunity;
import com.company.alop.crm.domain.opportunity.OpportunityStageHistory;
import com.company.alop.crm.domain.quotation.Quotation;
import com.company.alop.crm.domain.quotation.QuotationItem;
import com.company.alop.crm.domain.quotation.QuotationVersion;
import com.company.alop.crm.domain.repository.ActivityRepository;
import com.company.alop.crm.domain.repository.CustomerRepository;
import com.company.alop.crm.domain.repository.LeadRepository;
import com.company.alop.crm.domain.repository.OpportunityRepository;
import com.company.alop.crm.domain.repository.QuotationRepository;
import com.company.alop.crm.domain.repository.TaskRepository;
import com.company.alop.crm.domain.repository.ViewingRepository;
import com.company.alop.crm.domain.service.CrmDomainService;
import com.company.alop.crm.domain.task.CrmTask;
import com.company.alop.crm.domain.viewing.Viewing;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.LongSupplier;

/** Orchestrates CRM write use cases with tenant checks and durable events. */
public class CrmCommandHandler {

  private final CrmDomainService domainService;
  private final LeadRepository leads;
  private final CustomerRepository customers;
  private final OpportunityRepository opportunities;
  private final ViewingRepository viewings;
  private final QuotationRepository quotations;
  private final ActivityRepository activities;
  private final TaskRepository tasks;
  private final CrmEventPublisher publisher;
  private final LongSupplier ids;
  private final Clock clock;

  public CrmCommandHandler(
      CrmDomainService domainService, LeadRepository leads, CustomerRepository customers,
      OpportunityRepository opportunities, ViewingRepository viewings,
      QuotationRepository quotations, ActivityRepository activities, TaskRepository tasks,
      CrmEventPublisher publisher, LongSupplier ids, Clock clock) {
    this.domainService = Objects.requireNonNull(domainService, "domainService must not be null");
    this.leads = Objects.requireNonNull(leads, "leads must not be null");
    this.customers = Objects.requireNonNull(customers, "customers must not be null");
    this.opportunities = Objects.requireNonNull(opportunities, "opportunities must not be null");
    this.viewings = Objects.requireNonNull(viewings, "viewings must not be null");
    this.quotations = Objects.requireNonNull(quotations, "quotations must not be null");
    this.activities = Objects.requireNonNull(activities, "activities must not be null");
    this.tasks = Objects.requireNonNull(tasks, "tasks must not be null");
    this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
    this.ids = Objects.requireNonNull(ids, "ids must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public LeadDto createLead(CrmCommands.CreateLeadCommand cmd) {
    Instant now = clock.instant();
    if (leads.findByLeadNo(cmd.tenantId(), cmd.leadNo()).isPresent()) {
      throw new BusinessException(CrmErrors.DUPLICATE);
    }
    Lead lead = Lead.create(ids.getAsLong(), cmd.tenantId(), cmd.leadNo(), cmd.source(),
        cmd.name(), cmd.phoneCiphertext(), cmd.phoneHash(), cmd.email(), cmd.company(),
        cmd.requirement(), cmd.ownerUserId(), cmd.ownerTeamId(), now);
    leads.save(lead);
    publisher.publish(List.of(new LeadCreatedEvent(
        lead.id, lead.tenantId, lead.leadNo, lead.source, lead.name, now)));
    return CrmAssembler.toDto(lead);
  }

  public LeadDto actLead(CrmCommands.LeadActionCommand cmd) {
    Lead lead = leads.findLead(cmd.tenantId(), cmd.leadId())
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    Instant now = clock.instant();
    switch (normalize(cmd.action())) {
      case "ASSIGN" -> LeadAssignmentPolicy.assign(lead, lead.ownerUserId == null ? 1L : lead.ownerUserId,
          lead.ownerTeamId, now);
      case "CONTACT", "STARTCONTACT", "START_CONTACT" -> lead.startContact(now);
      case "QUALIFY" -> lead.qualify(now);
      case "CONVERT" -> lead.convert(now);
      case "INVALIDATE" -> lead.invalidate(now);
      default -> throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    leads.save(lead);
    return CrmAssembler.toDto(lead);
  }

  public CustomerDto createCustomer(CrmCommands.CreateCustomerCommand cmd) {
    Instant now = clock.instant();
    if (customers.findCustomerByNo(cmd.tenantId(), cmd.customerNo()).isPresent()) {
      throw new BusinessException(CrmErrors.DUPLICATE);
    }
    Customer customer = Customer.create(ids.getAsLong(), cmd.tenantId(), cmd.customerNo(),
        cmd.customerType(), cmd.customerName(), cmd.phoneCiphertext(), cmd.phoneHash(),
        cmd.email(), cmd.companyName(), cmd.source(), cmd.ownerUserId(), cmd.ownerTeamId(), now);
    customers.save(customer);
    publisher.publish(List.of(new CustomerCreatedEvent(customer.id, customer.tenantId,
        customer.customerNo, customer.customerType, customer.customerName, now)));
    return CrmAssembler.toDto(customer);
  }

  public CustomerDto actCustomer(CrmCommands.CustomerActionCommand cmd) {
    Customer customer = customers.findCustomer(cmd.tenantId(), cmd.customerId())
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    Instant now = clock.instant();
    switch (normalize(cmd.action())) {
      case "DEACTIVATE" -> customer.deactivate(now);
      case "REACTIVATE" -> customer.reactivate(now);
      case "BLACKLIST" -> customer.blacklist(now);
      case "UNBLACKLIST" -> customer.unblacklist(now);
      case "CHANGEOWNER", "CHANGE_OWNER", "ASSIGN" -> {
        Long old = customer.changeOwner(cmd.newOwnerId(), cmd.newOwnerTeamId(), now);
        customers.appendOwnershipHistory(new OwnershipHistory(
            ids.getAsLong(), customer.tenantId, customer.id, old, cmd.newOwnerId(),
            cmd.reason(), cmd.operatorId() == null ? 0L : cmd.operatorId(), now));
      }
      case "VERIFYPHONE", "VERIFY_PHONE" -> customer.verifyPhone(now);
      case "VERIFYEMAIL", "VERIFY_EMAIL" -> customer.verifyEmail(now);
      default -> throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    customers.save(customer);
    return CrmAssembler.toDto(customer);
  }

  public CustomerDto mergeCustomer(CrmCommands.MergeCustomerCommand cmd) {
    if (cmd.sourceCustomerId() == cmd.targetCustomerId()) {
      throw new BusinessException(CrmErrors.MERGE_CONFLICT);
    }
    Customer source = customers.findCustomer(cmd.tenantId(), cmd.sourceCustomerId())
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    Customer target = customers.findCustomer(cmd.tenantId(), cmd.targetCustomerId())
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    if (target.status == com.company.alop.crm.api.enums.CustomerStatus.MERGED) {
      throw new BusinessException(CrmErrors.MERGE_CONFLICT);
    }
    Instant now = clock.instant();
    source.mergeInto(target.id, now);
    customers.save(source);
    customers.appendMergeRecord(new CustomerMergeRecord(
        ids.getAsLong(), cmd.tenantId(), source.id, target.id,
        "{\"sourceNo\":\"" + source.customerNo + "\",\"targetNo\":\"" + target.customerNo + "\"}",
        cmd.operatorId(), now));
    return CrmAssembler.toDto(source);
  }

  public OpportunityDto createOpportunity(CrmCommands.CreateOpportunityCommand cmd) {
    Instant now = clock.instant();
    Opportunity opp = Opportunity.create(ids.getAsLong(), cmd.tenantId(), cmd.opportunityNo(),
        cmd.customerId(), cmd.opportunityType(), cmd.budgetMin(), cmd.budgetMax(),
        cmd.expectedStart(), cmd.expectedEnd(), cmd.preferredRegion(), cmd.ownerUserId(), now);
    opportunities.save(opp);
    return CrmAssembler.toDto(opp);
  }

  public OpportunityDto changeOpportunityStage(CrmCommands.OpportunityStageCommand cmd) {
    Opportunity opp = opportunities.findOpportunity(cmd.tenantId(), cmd.opportunityId())
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    Instant now = clock.instant();
    String target = normalize(cmd.targetStage());
    String from;
    if ("NEXT".equals(target)) {
      from = opp.moveToNext(now).name();
    } else if ("REOPEN".equals(target)) {
      from = opp.reopen(now).name();
    } else {
      from = opp.moveTo(com.company.alop.crm.api.enums.OpportunityStage.valueOf(target),
          cmd.lostReasonCode(), cmd.lostReason(), now).name();
    }
    opportunities.save(opp);
    long changedBy = cmd.operatorId() == null ? 0L : cmd.operatorId();
    opportunities.appendStageHistory(new OpportunityStageHistory(
        ids.getAsLong(), opp.tenantId, opp.id, from, opp.stage.name(), changedBy, now,
        null, cmd.lostReason()));
    publisher.publish(List.of(new OpportunityStageChangedEvent(
        opp.id, opp.tenantId, opp.opportunityNo, opp.customerId, from, opp.stage.name(),
        opp.lostReasonCode, now)));
    return CrmAssembler.toDto(opp);
  }

  public ViewingDto createViewing(CrmCommands.CreateViewingCommand cmd) {
    Viewing viewing = Viewing.create(ids.getAsLong(), cmd.tenantId(), cmd.viewingNo(),
        cmd.customerId(), cmd.opportunityId(), cmd.appointmentTime(), cmd.advisorId());
    viewings.save(viewing);
    return CrmAssembler.toDto(viewing);
  }

  public ViewingDto actViewing(CrmCommands.ViewingActionCommand cmd) {
    Viewing viewing = viewings.findViewing(cmd.tenantId(), cmd.viewingId())
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    Instant now = clock.instant();
    String action = normalize(cmd.action());
    switch (action) {
      case "CONFIRM" -> viewing.confirm();
      case "ARRIVE" -> viewing.arrive(now);
      case "COMPLETE" -> {
        viewing.complete(cmd.customerFeedback(), cmd.intentionLevel(), cmd.advisorComment(),
            cmd.nextFollowAt(), now);
        publisher.publish(List.of(new ViewingCompletedEvent(viewing.id, viewing.tenantId,
            viewing.viewingNo, viewing.customerId, viewing.opportunityId,
            viewing.intentionLevel, now)));
      }
      case "CANCEL" -> viewing.cancel();
      case "NOSHOW", "NO_SHOW" -> viewing.markNoShow();
      case "RESCHEDULE" -> viewing.reschedule(cmd.appointmentTime());
      default -> throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    viewings.save(viewing);
    return CrmAssembler.toDto(viewing);
  }

  public QuotationDto createQuotation(CrmCommands.CreateQuotationCommand cmd) {
    long quotationId = ids.getAsLong();
    List<QuotationItem> items = toItems(cmd.tenantId(), cmd.versionId(), cmd.items());
    Quotation quotation = domainService.createQuotation(
        quotationId, cmd.tenantId(), cmd.quotationNo(), cmd.customerId(), cmd.opportunityId(),
        cmd.versionId(), cmd.currency(), cmd.validFrom(), cmd.validUntil(),
        cmd.depositAmount(), cmd.billingCycleMonths(), cmd.createdBy(), items,
        cmd.specialApproval(), clock.instant());
    quotations.save(quotation);
    return CrmAssembler.toDto(quotation);
  }

  public QuotationDto addQuotationVersion(CrmCommands.AddQuotationVersionCommand cmd) {
    Quotation quotation = requireQuotation(cmd.tenantId(), cmd.quotationId());
    List<QuotationItem> items = toItems(cmd.tenantId(), cmd.versionId(), cmd.items());
    domainService.addQuotationVersion(quotation, cmd.versionId(), cmd.currency(),
        cmd.validFrom(), cmd.validUntil(), cmd.depositAmount(), cmd.billingCycleMonths(),
        cmd.createdBy(), items, cmd.specialApproval(), clock.instant());
    quotations.save(quotation);
    return CrmAssembler.toDto(quotation);
  }

  public QuotationDto actQuotation(CrmCommands.QuotationActionCommand cmd) {
    Quotation quotation = requireQuotation(cmd.tenantId(), cmd.quotationId());
    Instant now = clock.instant();
    String action = normalize(cmd.action());
    int versionNo = cmd.versionNo() <= 0 ? quotation.currentVersionNo : cmd.versionNo();
    List<DomainEvent> events = new ArrayList<>();
    switch (action) {
      case "SUBMIT", "SUBMITFORAPPROVAL", "SUBMIT_FOR_APPROVAL" -> quotation.submitForApproval(versionNo);
      case "APPROVE" -> quotation.approve(versionNo, cmd.approvalInstanceId());
      case "REJECTAPPROVAL", "REJECT_APPROVAL" -> quotation.rejectApproval(versionNo);
      case "SEND" -> {
        quotation.send(versionNo, now);
        events.add(new QuotationSentEvent(quotation.id, quotation.tenantId, quotation.quotationNo,
            quotation.customerId, quotation.opportunityId, versionNo,
            quotation.currentTotalAmount(), quotation.currentVersion().validUntil, now));
      }
      case "ACCEPT" -> {
        quotation.accept(versionNo, now);
        events.add(new QuotationAcceptedEvent(quotation.id, quotation.tenantId, quotation.quotationNo,
            quotation.customerId, quotation.opportunityId, versionNo,
            quotation.currentTotalAmount(), now));
      }
      case "REJECT" -> quotation.reject(versionNo);
      case "EXPIRE" -> {
        if (quotation.expireIfDue(now)) {
          events.add(new QuotationExpiredEvent(quotation.id, quotation.tenantId,
              quotation.quotationNo, versionNo, now));
        }
      }
      default -> throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    quotations.save(quotation);
    publisher.publish(events);
    return CrmAssembler.toDto(quotation);
  }

  public void recordActivity(CrmCommands.RecordActivityCommand cmd) {
    Instant now = clock.instant();
    activities.append(CrmActivity.record(ids.getAsLong(), cmd.tenantId(), cmd.customerId(),
        cmd.opportunityId(), cmd.activityType(), cmd.content(), cmd.operatorId(),
        cmd.nextFollowAt(), now));
  }

  public String createTask(CrmCommands.CreateTaskCommand cmd) {
    CrmTask task = CrmTask.create(ids.getAsLong(), cmd.tenantId(), cmd.taskNo(), cmd.customerId(),
        cmd.opportunityId(), cmd.taskType(), cmd.title(), cmd.dueAt(), cmd.ownerUserId());
    tasks.save(task);
    return task.status;
  }

  public String actTask(CrmCommands.TaskActionCommand cmd) {
    CrmTask task = tasks.findTask(cmd.tenantId(), cmd.taskId())
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    switch (normalize(cmd.action())) {
      case "COMPLETE" -> task.complete();
      case "CANCEL" -> task.cancel();
      default -> throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    tasks.save(task);
    return task.status;
  }

  private Quotation requireQuotation(long tenantId, long quotationId) {
    return quotations.findQuotation(tenantId, quotationId)
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
  }

  private static List<QuotationItem> toItems(
      long tenantId, long versionId, List<CrmCommands.QuotationItemCommand> commands) {
    if (commands == null || commands.isEmpty()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    List<QuotationItem> items = new ArrayList<>();
    for (CrmCommands.QuotationItemCommand c : commands) {
      items.add(QuotationItem.create(c.id(), tenantId, versionId, c.resourceUnitId(),
          c.offeringId(), c.startTime(), c.endTime(), c.quantity(), c.unitPrice(),
          c.guidancePrice(), c.floorPrice(), c.discountAmount()));
    }
    return items;
  }

  private static String normalize(String value) {
    return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
  }
}
