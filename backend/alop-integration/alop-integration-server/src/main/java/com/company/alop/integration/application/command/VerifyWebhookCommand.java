package com.company.alop.integration.application.command;

/** Command to verify an inbound webhook payload using raw bytes and X-Callback-Signature. */
public record VerifyWebhookCommand(
        long tenantId,
        String callbackPath,
        byte[] rawPayload,
        String callbackSignature,
        String traceId) {
}
