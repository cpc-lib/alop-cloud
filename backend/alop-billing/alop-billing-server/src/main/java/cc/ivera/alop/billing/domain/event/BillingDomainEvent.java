package cc.ivera.alop.billing.domain.event;

import cc.ivera.alop.billing.api.event.BillingEventType;
import java.time.Instant;

/**
 * Pure domain event marker produced by Billing aggregates and policies.
 */
public sealed interface BillingDomainEvent
    permits BillIssuedDomainEvent,
        BillCancelledDomainEvent,
        UtilityUsageCalculatedDomainEvent,
        UtilityUsageCorrectedDomainEvent,
        PropertyManagementFeeBilledDomainEvent {

  String eventId();

  BillingEventType eventType();

  long tenantId();

  long aggregateId();

  long aggregateVersion();

  Instant occurredAt();
}
