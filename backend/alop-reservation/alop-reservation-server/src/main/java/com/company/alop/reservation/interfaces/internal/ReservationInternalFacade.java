package com.company.alop.reservation.interfaces.internal;

import com.company.alop.reservation.api.client.ReservationCommandClient;
import com.company.alop.reservation.api.client.ReservationQueryClient;
import com.company.alop.reservation.api.dto.AvailabilityCheckDto;
import com.company.alop.reservation.api.dto.ReservationDto;
import com.company.alop.reservation.application.assembler.ReservationAssembler;
import com.company.alop.reservation.application.service.ReservationService;
import com.company.alop.reservation.domain.model.TimeSlot;
import com.company.alop.reservation.domain.repository.ConflictGroupProjectionRepository;
import com.company.alop.reservation.domain.service.ReservationConflictDomainService;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Internal RPC facade implementing cross-service reservation query and command contracts. */
public final class ReservationInternalFacade implements ReservationQueryClient, ReservationCommandClient {

  private final ReservationService reservationService;
  private final ConflictGroupProjectionRepository conflictGroupProjection;
  private final ReservationConflictDomainService conflictDomainService;

  public ReservationInternalFacade(
      ReservationService reservationService,
      ConflictGroupProjectionRepository conflictGroupProjection,
      ReservationConflictDomainService conflictDomainService) {
    this.reservationService = Objects.requireNonNull(reservationService, "reservationService must not be null");
    this.conflictGroupProjection = Objects.requireNonNull(
        conflictGroupProjection, "conflictGroupProjection must not be null");
    this.conflictDomainService = Objects.requireNonNull(
        conflictDomainService, "conflictDomainService must not be null");
  }

  @Override
  public Optional<ReservationDto> findById(long tenantId, long reservationId) {
    if (tenantId <= 0 || reservationId <= 0) {
      throw new IllegalArgumentException("tenantId and reservationId must be positive");
    }
    try {
      return reservationService.findReservation(tenantId, reservationId)
          .map(detail -> ReservationAssembler.toDto(tenantId, detail));
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to query reservation " + reservationId, ex);
    }
  }

  @Override
  public AvailabilityCheckDto checkAvailability(
      long tenantId, long resourceUnitId, Instant startTime, Instant endTime) {
    TimeSlot requested = new TimeSlot(startTime, endTime);
    Set<Long> peers = conflictGroupProjection.findPeerResourceIds(tenantId, resourceUnitId);
    ReservationConflictDomainService.ConflictCheckResult result = conflictDomainService.checkAvailability(
        tenantId, resourceUnitId, peers, requested, Map.of());
    return new AvailabilityCheckDto(
        tenantId,
        resourceUnitId,
        startTime,
        endTime,
        result.available(),
        result.conflictingResourceUnitIds(),
        result.available() ? null : "CONFLICTING_OCCUPANCY");
  }

  @Override
  public CommandResult commit(
      long tenantId, long reservationId, long agreementId, String requestId, Integer expectedVersion) {
    try {
      ReservationService.ReservationResult res = reservationService.commitReservation(
          tenantId, reservationId, agreementId, requestId, expectedVersion);
      return new CommandResult(res.reservationId(), res.reservationNo(), res.status());
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to commit reservation " + reservationId, ex);
    }
  }

  @Override
  public CommandResult expire(
      long tenantId, long reservationId, String requestId, Integer expectedVersion) {
    try {
      ReservationService.ReservationResult res = reservationService.expireReservation(
          tenantId, reservationId, requestId, expectedVersion);
      return new CommandResult(res.reservationId(), res.reservationNo(), res.status());
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to expire reservation " + reservationId, ex);
    }
  }

  @Override
  public CommandResult release(
      long tenantId, long reservationId, String reason, Integer expectedVersion) {
    try {
      ReservationService.ReservationResult res = reservationService.releaseReservation(
          tenantId, reservationId, reason, expectedVersion);
      return new CommandResult(res.reservationId(), res.reservationNo(), res.status());
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to release reservation " + reservationId, ex);
    }
  }
}
