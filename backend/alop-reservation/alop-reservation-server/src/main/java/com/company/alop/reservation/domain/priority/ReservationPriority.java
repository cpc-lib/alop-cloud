package com.company.alop.reservation.domain.priority;

/** Priority tiers for competing reservation hold requests. */
public enum ReservationPriority {
  STANDARD(10),
  VIP(20),
  CORPORATE_CONTRACT(30),
  URGENT_HOLD(40);

  private final int rank;

  ReservationPriority(int rank) {
    this.rank = rank;
  }

  public int rank() {
    return rank;
  }

  public boolean outranks(ReservationPriority other) {
    return this.rank > other.rank;
  }
}
