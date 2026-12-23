package com.company.alop.crm.application.saga;

import com.company.alop.crm.domain.lead.Lead;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.crm.domain.repository.LeadRepository;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Converts a qualified lead by provisioning customer/opportunity first, then marking the lead
 * CONVERTED. Failures before conversion leave the lead QUALIFIED for safe retry.
 */
public class LeadConversionSagaCoordinator {

  private final LeadRepository leads;
  private final CustomerConversionPort conversionPort;
  private final Clock clock;

  public LeadConversionSagaCoordinator(
      LeadRepository leads, CustomerConversionPort conversionPort, Clock clock) {
    this.leads = Objects.requireNonNull(leads, "leads must not be null");
    this.conversionPort = Objects.requireNonNull(conversionPort, "conversionPort must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public CustomerConversionPort.ConversionResult convert(long tenantId, long leadId) {
    Lead lead = leads.findLead(tenantId, leadId)
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    if (lead.status != com.company.alop.crm.api.enums.LeadStatus.QUALIFIED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    CustomerConversionPort.ConversionResult result = conversionPort.provision(lead);
    Instant now = clock.instant();
    lead.convert(now);
    leads.save(lead);
    return result;
  }
}
