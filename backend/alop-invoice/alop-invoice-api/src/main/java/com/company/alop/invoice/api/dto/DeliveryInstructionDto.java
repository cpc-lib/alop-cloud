package com.company.alop.invoice.api.dto;

import java.time.Instant;
import java.util.List;

/** Summary projection of an invoice email delivery instruction. */
public record DeliveryInstructionDto(
    long instructionId,
    long tenantId,
    long invoiceId,
    long applicationId,
    String deliveryType,
    String source,
    Long parentInstructionId,
    String templateCode,
    String status,
    Instant requestedAt,
    Instant sentAt,
    List<DeliveryRecipientDto> recipients,
    int version) {}
