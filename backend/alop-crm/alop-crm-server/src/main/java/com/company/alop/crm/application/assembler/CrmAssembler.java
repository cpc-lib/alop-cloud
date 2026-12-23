package com.company.alop.crm.application.assembler;

import com.company.alop.crm.api.dto.Customer360Dto;
import com.company.alop.crm.api.dto.CustomerDto;
import com.company.alop.crm.api.dto.LeadDto;
import com.company.alop.crm.api.dto.OpportunityDto;
import com.company.alop.crm.api.dto.QuotationDto;
import com.company.alop.crm.api.dto.ViewingDto;
import com.company.alop.crm.domain.customer.Customer;
import com.company.alop.crm.domain.lead.Lead;
import com.company.alop.crm.domain.opportunity.Opportunity;
import com.company.alop.crm.domain.quotation.Quotation;
import com.company.alop.crm.domain.quotation.QuotationItem;
import com.company.alop.crm.domain.quotation.QuotationVersion;
import com.company.alop.crm.domain.viewing.Viewing;
import java.util.List;

/** Maps CRM aggregates to published DTOs. */
public final class CrmAssembler {

  private CrmAssembler() {}

  public static LeadDto toDto(Lead lead) {
    return new LeadDto(lead.id, lead.tenantId, lead.leadNo, lead.source, lead.name,
        lead.company, lead.ownerUserId, lead.status, lead.version, lead.createdAt);
  }

  public static CustomerDto toDto(Customer c) {
    return new CustomerDto(c.id, c.tenantId, c.customerNo, c.customerType, c.customerName,
        c.email, c.ownerUserId, c.ownerTeamId, c.status, c.mergedToCustomerId, c.version);
  }

  public static OpportunityDto toDto(Opportunity o) {
    return new OpportunityDto(o.id, o.tenantId, o.opportunityNo, o.customerId, o.opportunityType,
        o.stage, o.lostReasonCode, o.lostReason, o.ownerUserId, o.version, o.stageEnterAt);
  }

  public static ViewingDto toDto(Viewing v) {
    return new ViewingDto(v.id, v.tenantId, v.viewingNo, v.customerId, v.opportunityId,
        v.appointmentTime, v.advisorId, v.status, v.intentionLevel, v.customerFeedback,
        v.completedAt);
  }

  public static QuotationDto toDto(Quotation q) {
    QuotationVersion v = q.currentVersion();
    return new QuotationDto(q.id, q.tenantId, q.quotationNo, q.customerId, q.opportunityId,
        q.currentVersionNo, q.status, q.version, toVersionDto(v));
  }

  public static QuotationDto.Version toVersionDto(QuotationVersion v) {
    return new QuotationDto.Version(v.id, v.versionNo, v.currency, v.validFrom, v.validUntil,
        v.subtotalAmount, v.discountAmount, v.totalAmount, v.depositAmount, v.status,
        v.items.stream().map(CrmAssembler::toItemDto).toList());
  }

  public static QuotationDto.Item toItemDto(QuotationItem i) {
    return new QuotationDto.Item(i.id, i.resourceUnitId, i.offeringId, i.quantity, i.unitPrice,
        i.floorPrice, i.discountAmount, i.finalAmount);
  }

  public static Customer360Dto toCustomer360(
      Customer customer, List<Opportunity> opportunities, List<Viewing> viewings,
      List<Quotation> quotations) {
    return new Customer360Dto(customer.tenantId, customer.id, toDto(customer),
        opportunities.stream().map(CrmAssembler::toDto).toList(),
        viewings.stream().map(CrmAssembler::toDto).toList(),
        quotations.stream().map(CrmAssembler::toDto).toList());
  }
}
