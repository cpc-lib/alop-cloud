package com.company.alop.ownersettlement.application.command;

import com.company.alop.ownersettlement.api.enums.OwnerType;

public record CreatePropertyOwnerCommand(
    long tenantId,
    String ownerNo,
    OwnerType ownerType,
    String ownerName,
    String taxNo,
    String idempotencyKey) {}
