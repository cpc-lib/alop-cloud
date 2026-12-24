package com.company.alop.iam.domain.event;

import java.time.Instant;

/** Base contract for IAM domain events produced within the bounded context. */
public sealed interface IamDomainEvent
    permits MembershipDisabledEvent, PermissionChangedEvent, SupportSessionAuditEvent {
  String eventId();

  String eventType();

  long tenantId();

  Instant occurredAt();
}
