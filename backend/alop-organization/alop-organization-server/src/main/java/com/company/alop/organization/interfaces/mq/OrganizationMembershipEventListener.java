package com.company.alop.organization.interfaces.mq;

import com.company.alop.organization.application.saga.MembershipOffboardingTransferSaga;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Inbound MQ listener handling {@code MembershipDisabled} events by triggering the idempotent
 * {@link MembershipOffboardingTransferSaga}.
 */
public class OrganizationMembershipEventListener {

  public record MembershipDisabledPayload(
      String eventId,
      long tenantId,
      long membershipId,
      Long replacementOwnerId,
      List<MembershipOffboardingTransferSaga.PendingOwnershipItem> pendingItems,
      long operatorMembershipId,
      Instant occurredAt) {
  }

  private final MembershipOffboardingTransferSaga saga;

  public OrganizationMembershipEventListener(MembershipOffboardingTransferSaga saga) {
    this.saga = Objects.requireNonNull(saga, "saga must not be null");
  }

  public MembershipOffboardingTransferSaga.SagaResult onMembershipDisabled(MembershipDisabledPayload payload) {
    Objects.requireNonNull(payload, "payload must not be null");
    return saga.execute(
        payload.eventId(),
        payload.tenantId(),
        payload.membershipId(),
        payload.replacementOwnerId(),
        payload.pendingItems(),
        payload.operatorMembershipId(),
        payload.occurredAt());
  }
}
