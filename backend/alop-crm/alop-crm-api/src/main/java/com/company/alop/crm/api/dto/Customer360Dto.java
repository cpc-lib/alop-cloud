package com.company.alop.crm.api.dto;

import java.util.List;

public record Customer360Dto(
    long tenantId,
    long customerId,
    CustomerDto customer,
    List<OpportunityDto> opportunities,
    List<ViewingDto> viewings,
    List<QuotationDto> quotations) {}
