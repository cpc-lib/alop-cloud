package com.company.alop.integration.api.event;

import java.time.Instant;

/** Event emitted when credential metadata is rotated to a new reference version. */
public record CredentialRotatedEvent(
        String eventId,
        long tenantId,
        long credentialMetadataId,
        String providerCode,
        int previousKeyVersion,
        int newKeyVersion,
        Instant occurredAt) implements IntegrationDomainEventContract {

    public static final String EVENT_TYPE = "CredentialRotated";

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }
}
