package com.company.alop.reservation.infrastructure.persistence.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for lock-free optimistic-CAS reservations and occupancy guards. */
public interface ReservationMapper {

  Long queryGuardVersion(@Param("tenantId") long tenantId, @Param("resourceUnitId") long resourceUnitId);

  int insertGuard(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("updatedAt") LocalDateTime updatedAt);

  int bumpGuardVersionCas(
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("expectedVersion") long expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  Integer hasOverlappingOccupancy(
      @Param("tenantId") long tenantId,
      @Param("resourceIds") Collection<Long> resourceIds,
      @Param("startTime") LocalDateTime startTime,
      @Param("endTime") LocalDateTime endTime);

  int insertReservation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("reservationNo") String reservationNo,
      @Param("customerId") long customerId,
      @Param("quotationVersionId") long quotationVersionId,
      @Param("holdExpireAt") LocalDateTime holdExpireAt,
      @Param("now") LocalDateTime now);

  int insertReservationItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("reservationId") long reservationId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("offeringId") long offeringId,
      @Param("startTime") LocalDateTime startTime,
      @Param("endTime") LocalDateTime endTime,
      @Param("quotedPrice") BigDecimal quotedPrice);

  int insertOccupancy(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("startTime") LocalDateTime startTime,
      @Param("endTime") LocalDateTime endTime,
      @Param("sourceId") long sourceId);

  int cancelReservationCas(
      @Param("tenantId") long tenantId,
      @Param("reservationId") long reservationId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int releaseHeldOccupancyByReservation(
      @Param("tenantId") long tenantId,
      @Param("reservationId") long reservationId);

  long countReservations(
      @Param("tenantId") long tenantId,
      @Param("customerId") Long customerId,
      @Param("status") String status);

  List<Map<String, Object>> listReservations(
      @Param("tenantId") long tenantId,
      @Param("customerId") Long customerId,
      @Param("status") String status,
      @Param("limit") int limit,
      @Param("offset") int offset);

  Map<String, Object> findReservationSummary(
      @Param("tenantId") long tenantId,
      @Param("reservationId") long reservationId);

  List<Map<String, Object>> listReservationItems(
      @Param("tenantId") long tenantId,
      @Param("reservationId") long reservationId);

  List<Map<String, Object>> listOverdueHeldReservations(
      @Param("now") LocalDateTime now,
      @Param("limit") int limit);

  int transitionReservationCas(
      @Param("tenantId") long tenantId,
      @Param("reservationId") long reservationId,
      @Param("targetStatus") String targetStatus,
      @Param("convertedAgreementId") Long convertedAgreementId,
      @Param("allowedFromStatuses") Collection<String> allowedFromStatuses,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateOccupancyByReservation(
      @Param("tenantId") long tenantId,
      @Param("reservationId") long reservationId,
      @Param("targetStatus") String targetStatus);
}
