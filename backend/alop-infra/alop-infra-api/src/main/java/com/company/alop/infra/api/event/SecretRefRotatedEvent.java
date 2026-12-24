package com.company.alop.infra.api.event;

import java.time.Instant;

/** Emitted when an opaque secret reference is rotated to a new KMS/Vault path version. */
public record SecretRefRotatedEvent(
        String eventId,
        long tenantId,
        String secretKey,
        String provider,
        int newKeyVersion,
        Instant occurredAt) {
}
