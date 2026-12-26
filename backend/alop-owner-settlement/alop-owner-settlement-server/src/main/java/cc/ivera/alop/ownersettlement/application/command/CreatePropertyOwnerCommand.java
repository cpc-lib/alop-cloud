package cc.ivera.alop.ownersettlement.application.command;

import cc.ivera.alop.ownersettlement.api.enums.OwnerType;

public record CreatePropertyOwnerCommand(
    long tenantId,
    String ownerNo,
    OwnerType ownerType,
    String ownerName,
    String taxNo,
    String idempotencyKey) {}
