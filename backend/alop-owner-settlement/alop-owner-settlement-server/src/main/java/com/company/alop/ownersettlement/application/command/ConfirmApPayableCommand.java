package com.company.alop.ownersettlement.application.command;

import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;

public record ConfirmApPayableCommand(
    long tenantId,
    long statementId,
    long apPayableId,
    OwnerPayableStatus payableStatus,
    String idempotencyKey) {}
