package com.company.alop.iam.infrastructure.mq;

import com.company.alop.iam.domain.event.IamDomainEvent;
import com.company.alop.iam.domain.event.MembershipDisabledEvent;
import com.company.alop.iam.domain.event.PermissionChangedEvent;
import com.company.alop.iam.domain.event.SupportSessionAuditEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Converts {@link IamDomainEvent} instances into structured outbox envelope payloads. */
public final class IamOutboxEventPublisher {

  public record OutboxEnvelope(
      String eventId,
      String routingKey,
      String eventType,
      long tenantId,
      String occurredAt,
      Map<String, Object> payload) {
  }

  public OutboxEnvelope toEnvelope(IamDomainEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    Map<String, Object> payload = new LinkedHashMap<>();
    String routingKey;
    switch (event) {
      case MembershipDisabledEvent e -> {
        routingKey = IamEventRoutingKeys.MEMBERSHIP_DISABLED;
        payload.put("membershipId", e.membershipId());
        payload.put("userId", e.userId());
        payload.put("targetStatus", e.targetStatus());
        payload.put("reason", e.reason());
      }
      case PermissionChangedEvent e -> {
        routingKey = IamEventRoutingKeys.PERMISSION_CHANGED;
        payload.put("roleId", e.roleId());
        payload.put("membershipId", e.membershipId());
        payload.put("changeType", e.changeType());
      }
      case SupportSessionAuditEvent e -> {
        routingKey = IamEventRoutingKeys.SUPPORT_SESSION_AUDITED;
        payload.put("staffUserId", e.staffUserId());
        payload.put("sessionId", e.sessionId());
        payload.put("action", e.action());
        payload.put("reason", e.reason());
      }
    }
    return new OutboxEnvelope(
        event.eventId(),
        routingKey,
        event.eventType(),
        event.tenantId(),
        event.occurredAt().toString(),
        Map.copyOf(payload));
  }
}
