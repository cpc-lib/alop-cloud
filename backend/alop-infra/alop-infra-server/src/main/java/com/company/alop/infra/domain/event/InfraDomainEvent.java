package com.company.alop.infra.domain.event;

import java.time.Instant;

/** Sealed base contract for domain events raised inside {@code alop-infra}. */
public sealed interface InfraDomainEvent
        permits InfraDomainEvent.IntegrationTaskStateChanged,
                InfraDomainEvent.SecretRefRotated,
                InfraDomainEvent.AuditLogged {

    String eventId();

    long tenantId();

    String eventType();

    Instant occurredAt();

    record IntegrationTaskStateChanged(
            String eventId,
            long tenantId,
            long taskId,
            String taskType,
            String businessRef,
            String previousStatus,
            String newStatus,
            Instant occurredAt) implements InfraDomainEvent {
        @Override
        public String eventType() {
            return "IntegrationTaskStateChanged";
        }
    }

    record SecretRefRotated(
            String eventId,
            long tenantId,
            String secretKey,
            String provider,
            int newKeyVersion,
            Instant occurredAt) implements InfraDomainEvent {
        @Override
        public String eventType() {
            return "SecretRefRotated";
        }
    }

    record AuditLogged(
            String eventId,
            long tenantId,
            long auditId,
            String category,
            String action,
            String resourceType,
            String resourceId,
            Instant occurredAt) implements InfraDomainEvent {
        @Override
        public String eventType() {
            return "AuditLogged";
        }
    }
}
