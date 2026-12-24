package com.company.alop.ownersettlement.api.event;

import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import java.time.Instant;

/** Confirmation fed back by AP once OwnerPayable creation or payout state changes. */
public record ApPayableConfirmedEvent(
    String eventId,
    long tenantId,
    long statementId,
    long apPayableId,
    OwnerPayableStatus payableStatus,
    String idempotencyKey,
    Instant confirmedAt) {}
