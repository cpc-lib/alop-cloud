package com.company.alop.finance.api.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record AllocationDto(
    long id,
    long tenantId,
    long collectionId,
    long receivableId,
    BigDecimal amount,
    String allocationType,
    long operatorId,
    Instant allocatedAt,
    String status) {}
