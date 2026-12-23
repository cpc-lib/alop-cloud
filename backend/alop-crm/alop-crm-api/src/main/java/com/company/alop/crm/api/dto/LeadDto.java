package com.company.alop.crm.api.dto;

import com.company.alop.crm.api.enums.LeadStatus;
import java.time.Instant;

public record LeadDto(
    long id,
    long tenantId,
    String leadNo,
    String source,
    String name,
    String company,
    Long ownerUserId,
    LeadStatus status,
    int version,
    Instant createdAt) {}
