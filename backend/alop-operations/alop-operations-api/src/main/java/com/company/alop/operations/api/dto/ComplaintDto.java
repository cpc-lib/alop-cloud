package com.company.alop.operations.api.dto;

import com.company.alop.operations.api.enums.ComplaintStatus;
import java.time.Instant;

/** Published read model for a customer complaint. */
public record ComplaintDto(
    long id,
    long tenantId,
    String complaintNo,
    long customerId,
    Long workOrderId,
    String category,
    String description,
    ComplaintStatus status,
    String resolution,
    int version,
    Instant createdAt) {}
