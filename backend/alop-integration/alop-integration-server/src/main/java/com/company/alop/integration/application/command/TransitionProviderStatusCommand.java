package com.company.alop.integration.application.command;

import com.company.alop.integration.api.enums.ProviderStatus;

/** Command to transition an external provider state explicitly (no generic status update). */
public record TransitionProviderStatusCommand(
        long tenantId,
        long operatorId,
        long providerId,
        ProviderStatus targetStatus,
        int expectedVersion,
        String reason,
        String traceId) {
}
