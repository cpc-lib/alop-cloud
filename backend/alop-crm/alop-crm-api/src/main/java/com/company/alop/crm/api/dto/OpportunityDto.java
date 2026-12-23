package com.company.alop.crm.api.dto;

import com.company.alop.crm.api.enums.OpportunityStage;
import java.time.Instant;

public record OpportunityDto(
    long id,
    long tenantId,
    String opportunityNo,
    long customerId,
    String opportunityType,
    OpportunityStage stage,
    String lostReasonCode,
    String lostReason,
    Long ownerUserId,
    int version,
    Instant stageEnterAt) {}
