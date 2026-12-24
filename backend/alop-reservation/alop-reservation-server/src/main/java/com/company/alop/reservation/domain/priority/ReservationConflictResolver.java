package com.company.alop.reservation.domain.priority;

import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;

/**
 * Deterministic resolver for competing reservation hold requests.
 * Highest priority wins; ties break by earliest {@code requestedAt}, then lowest {@code reservationId}.
 */
public final class ReservationConflictResolver {

  public record Candidate(
      long tenantId,
      long reservationId,
      ReservationPriority priority,
      Instant requestedAt) {

    public Candidate {
      if (tenantId <= 0 || reservationId <= 0) {
        throw new IllegalArgumentException("tenantId and reservationId must be positive");
      }
      Objects.requireNonNull(priority, "priority must not be null");
      Objects.requireNonNull(requestedAt, "requestedAt must not be null");
    }
  }

  public static final Comparator<Candidate> ORDER = Comparator
      .comparingInt((Candidate c) -> c.priority().rank()).reversed()
      .thenComparing(Candidate::requestedAt)
      .thenComparingLong(Candidate::reservationId);

  private ReservationConflictResolver() {
  }

  public static Candidate selectWinner(Candidate first, Candidate second) {
    Objects.requireNonNull(first, "first must not be null");
    Objects.requireNonNull(second, "second must not be null");
    if (first.tenantId() != second.tenantId()) {
      throw new IllegalArgumentException("cannot compare reservation candidates across tenants");
    }
    return ORDER.compare(first, second) <= 0 ? first : second;
  }
}
