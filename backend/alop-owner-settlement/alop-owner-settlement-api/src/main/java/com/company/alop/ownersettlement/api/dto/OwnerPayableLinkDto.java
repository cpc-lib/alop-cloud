package com.company.alop.ownersettlement.api.dto;

import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import java.time.Instant;

/** DTO representing the handoff link from an approved statement to an AP OwnerPayable. */
public record OwnerPayableLinkDto(
    long statementId,
    String apPayableSourceType,
    String apPayableSourceId,
    Long apPayableId,
    OwnerPayableStatus payableStatus,
    Instant confirmedAt) {}
