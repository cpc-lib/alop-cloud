package com.company.alop.ownersettlement.application.command;

import java.time.LocalDate;

public record CalculateOwnerSettlementCommand(
    long tenantId,
    String batchNo,
    long ownerId,
    LocalDate periodStart,
    LocalDate periodEnd,
    String currency,
    String idempotencyKey) {}
