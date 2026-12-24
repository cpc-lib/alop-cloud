package com.company.alop.integration.domain.event;

import java.time.Instant;

/** Raised when credential metadata finishes rotating to a new reference version. */
public record CredentialMetadataRotatedEvent(
        String eventId,
        long tenantId,
        long credentialMetadataId,
        String providerCode,
        int oldKeyVersion,
        int newKeyVersion,
        Instant occurredAt) implements DomainEvent {
}
