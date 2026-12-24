package com.company.alop.reservation.domain.repository;

import com.company.alop.reservation.domain.reservation.Reservation;
import java.util.Optional;

/** Domain repository interface for tenant-scoped {@link Reservation} aggregates. */
public interface ReservationRepository {

  Optional<Reservation> findById(long tenantId, long reservationId);

  Optional<Reservation> findByReservationNo(long tenantId, String reservationNo);

  boolean existsByReservationNo(long tenantId, String reservationNo);

  void save(Reservation reservation);
}
