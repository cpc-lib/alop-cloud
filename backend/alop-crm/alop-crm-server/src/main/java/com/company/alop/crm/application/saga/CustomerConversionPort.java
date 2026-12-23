package com.company.alop.crm.application.saga;

import com.company.alop.crm.domain.lead.Lead;

/** Port that provisions a customer and opportunity from a qualified lead. */
public interface CustomerConversionPort {

  record ConversionResult(long customerId, long opportunityId) {}

  ConversionResult provision(Lead lead);
}
