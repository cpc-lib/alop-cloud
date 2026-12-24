package com.company.alop.invoice.application.command;

import java.time.Instant;

/** Command applying a Notification Service delivery callback/event to a DeliveryInstruction. */
public record ApplyNotificationDeliveryResultCommand(
    long tenantId,
    long instructionId,
    String eventType,
    String failureReason,
    Instant occurredAt) {}
