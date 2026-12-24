package com.company.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record BillEntity(
    long id,
    long tenantId,
    String billNo,
    long agreementId,
    long customerId,
    LocalDateTime periodStart,
    LocalDateTime periodEnd,
    BigDecimal originalAmount,
    BigDecimal payableAmount,
    LocalDate dueDate,
    String status,
    int version) {}
