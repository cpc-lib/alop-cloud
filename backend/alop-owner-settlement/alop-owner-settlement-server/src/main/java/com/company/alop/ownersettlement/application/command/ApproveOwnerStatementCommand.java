package com.company.alop.ownersettlement.application.command;

public record ApproveOwnerStatementCommand(
    long tenantId,
    long statementId,
    int expectedVersion,
    String reason,
    String idempotencyKey) {}
