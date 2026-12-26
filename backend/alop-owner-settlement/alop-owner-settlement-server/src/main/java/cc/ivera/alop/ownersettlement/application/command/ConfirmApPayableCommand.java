package cc.ivera.alop.ownersettlement.application.command;

import cc.ivera.alop.ownersettlement.api.enums.OwnerPayableStatus;

public record ConfirmApPayableCommand(
    long tenantId,
    long statementId,
    long apPayableId,
    OwnerPayableStatus payableStatus,
    String idempotencyKey) {}
