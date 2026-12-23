package com.company.alop.agreement.api.dto;

import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.api.enums.AgreementType;
import java.math.BigDecimal;
import java.time.Instant;

/** Published read model for an agreement. */
public record AgreementView(
    long id,
    long tenantId,
    String agreementNo,
    AgreementType agreementType,
    long customerId,
    long sourceQuotationVersionId,
    long sourceReservationId,
    Long previousAgreementId,
    Instant signTime,
    Instant startTime,
    Instant endTime,
    String currency,
    BigDecimal totalAmount,
    BigDecimal depositAmount,
    AgreementStatus status,
    String expiryStage,
    String workflowInstanceId,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
