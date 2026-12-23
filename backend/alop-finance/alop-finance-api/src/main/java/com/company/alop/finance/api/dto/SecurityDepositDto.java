package com.company.alop.finance.api.dto;

import com.company.alop.finance.api.enums.SecurityDepositStatus;
import java.math.BigDecimal;

public record SecurityDepositDto(
    long id,
    long tenantId,
    long agreementId,
    long customerId,
    String currency,
    BigDecimal requiredAmount,
    BigDecimal receivedAmount,
    BigDecimal deductedAmount,
    BigDecimal refundedAmount,
    BigDecimal reservedRefundAmount,
    BigDecimal availableBalance,
    SecurityDepositStatus status,
    int version) {}
