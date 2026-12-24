package com.company.alop.reservation.interfaces.mq;

import com.company.alop.reservation.domain.repository.ConflictGroupProjectionRepository;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Idempotent Inbox consumer for {@code asset.conflict-group.*} events published by {@code alop-asset}.
 * Maintains the local read-only projection used for conflict pre-checks.
 */
public final class ConflictGroupEventConsumer {

  public enum EventType {
    CREATED,
    MEMBERS_UPDATED,
    DISSOLVED
  }

  public record ConflictGroupEvent(
      String eventId,
      long tenantId,
      long groupId,
      EventType type,
      Set<Long> memberResourceUnitIds) {

    public ConflictGroupEvent {
      if (eventId == null || eventId.isBlank()) {
        throw new IllegalArgumentException("eventId must not be blank");
      }
      if (tenantId <= 0 || groupId <= 0) {
        throw new IllegalArgumentException("tenantId and groupId must be positive");
      }
      Objects.requireNonNull(type, "type must not be null");
      memberResourceUnitIds = memberResourceUnitIds == null
          ? Set.of()
          : Set.copyOf(memberResourceUnitIds);
    }
  }

  private final ConflictGroupProjectionRepository projectionRepository;
  private final Set<String> processedEventIds = ConcurrentHashMap.newKeySet();

  public ConflictGroupEventConsumer(ConflictGroupProjectionRepository projectionRepository) {
    this.projectionRepository = Objects.requireNonNull(
        projectionRepository, "projectionRepository must not be null");
  }

  /**
   * Applies an incoming conflict-group event at most once per {@code eventId}.
   *
   * @return {@code true} if applied, {@code false} if skipped as a duplicate.
   */
  public boolean onEvent(ConflictGroupEvent event) {
    Objects.requireNonNull(event, "event must not be null");
    String dedupKey = event.tenantId() + ":" + event.eventId();
    if (!processedEventIds.add(dedupKey)) {
      return false;
    }
    switch (event.type()) {
      case CREATED, MEMBERS_UPDATED ->
          projectionRepository.replaceGroupMembers(
              event.tenantId(), event.groupId(), event.memberResourceUnitIds());
      case DISSOLVED ->
          projectionRepository.removeGroup(event.tenantId(), event.groupId());
    }
    return true;
  }
}
