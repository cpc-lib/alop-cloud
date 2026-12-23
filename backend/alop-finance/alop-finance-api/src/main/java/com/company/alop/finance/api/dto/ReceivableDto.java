package com.company.alop.finance.api.dto;

import com.company.alop.finance.api.enums.ReceivableStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

public record ReceivableDto(
    long id,
    long tenantId,
    String receivableNo,
    long customerId,
    long agreementId,
    long billId,
    String chargeType,
    LocalDate dueDate,
    BigDecimal receivableAmount,
    BigDecimal allocatedAmount,
    BigDecimal outstandingAmount,
    ReceivableStatus status,
    int version) {}
