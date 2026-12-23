package com.company.alop.finance.api.dto;

import java.math.BigDecimal;
import java.util.List;

public record Finance360Dto(
    long tenantId,
    long customerId,
    BigDecimal totalOutstanding,
    BigDecimal totalUnallocatedCollection,
    BigDecimal heldDepositBalance,
    List<ReceivableDto> receivables,
    List<CollectionDto> collections) {}
