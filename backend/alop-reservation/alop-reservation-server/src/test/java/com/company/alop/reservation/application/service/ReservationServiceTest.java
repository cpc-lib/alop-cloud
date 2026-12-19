package com.company.alop.reservation.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ReservationServiceTest {

  @Test
  void preventsTimeOverlapAcrossConflictGroupAndAllowsRebookingAfterCancel() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:resv_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE resource_schedule_guard (tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, schedule_version BIGINT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL, PRIMARY KEY(tenant_id,resource_unit_id))");
      st.execute("CREATE TABLE resource_occupancy (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, occupancy_type VARCHAR(32) NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NULL, quotation_version_id BIGINT NOT NULL, hold_expire_at TIMESTAMP NOT NULL, deposit_required TINYINT NOT NULL DEFAULT 0, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deposit_paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, converted_agreement_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reservation_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, quoted_price DECIMAL(18,2) NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(1000L);
    ReservationService service = new ReservationService(ds, ids::incrementAndGet, Clock.systemUTC());
    Instant start = Instant.parse("2026-12-20T00:00:00Z");
    Instant end = Instant.parse("2026-12-25T00:00:00Z");
    Instant expire = Instant.parse("2026-12-19T00:00:00Z");

    // 1. Reserve Room 101 (conflict peer: Whole Floor 100)
    ReservationService.ReservationResult r1 = service.createReservation(
        10L, "RES-001", 501L, 601L, expire,
        List.of(new ReservationService.ReservationItemCmd(101L, 701L, start, end, new BigDecimal("5000.00"), Set.of(100L))));
    assertEquals("HELD", r1.status());

    // 2. Overlapping reservation on Whole Floor 100 (conflict peer: Room 101) rejected!
    assertThrows(BusinessException.class, () -> service.createReservation(
        10L, "RES-002", 502L, 602L, expire,
        List.of(new ReservationService.ReservationItemCmd(100L, 700L,
            Instant.parse("2026-12-22T00:00:00Z"), Instant.parse("2026-12-26T00:00:00Z"),
            new BigDecimal("20000.00"), Set.of(101L)))));

    // 3. Cancel RES-001 -> releases occupancy -> Whole Floor 100 can now be reserved!
    service.cancelReservation(10L, r1.reservationId(), 0);
    ReservationService.ReservationResult r2 = service.createReservation(
        10L, "RES-003", 502L, 602L, expire,
        List.of(new ReservationService.ReservationItemCmd(100L, 700L, start, end, new BigDecimal("20000.00"), Set.of(101L))));
    assertEquals("HELD", r2.status());

    // 4. Confirm -> Commit -> Release + List/Detail/Expire lifecycle
    assertEquals(2L, service.listReservations(10L, null, null, 1, 20).total());
    assertEquals(1, service.findReservation(10L, r2.reservationId()).orElseThrow().items().size());
    assertEquals("CONFIRMED", service.confirmReservation(10L, r2.reservationId(), 9001L, 0).status());
    assertEquals("COMMITTED", service.commitReservation(10L, r2.reservationId(), 8001L, "req-commit-1", 1).status());
    assertEquals("COMMITTED", service.commitReservation(10L, r2.reservationId(), 8001L, "req-commit-1", 1).status());
    assertEquals("RELEASED", service.releaseReservation(10L, r2.reservationId(), "agreement rollback", 2).status());

    ReservationService.ReservationResult r3 = service.createReservation(
        10L, "RES-004", 503L, 603L, expire,
        List.of(new ReservationService.ReservationItemCmd(101L, 701L, start, end, new BigDecimal("5000.00"), Set.of())));
    assertEquals("EXPIRED", service.expireReservation(10L, r3.reservationId(), "job-expire-1", 0).status());

    // 5. Batch expiry job expires only overdue HELD reservations and leaves future holds untouched
    Instant pastHold = Instant.now().minusSeconds(60);
    Instant futureHold = Instant.now().plusSeconds(3600);
    ReservationService.ReservationResult overdue = service.createReservation(
        10L, "RES-005", 504L, 604L, pastHold,
        List.of(new ReservationService.ReservationItemCmd(102L, 702L, start, end, new BigDecimal("3000.00"), Set.of())));
    ReservationService.ReservationResult active = service.createReservation(
        10L, "RES-006", 505L, 605L, futureHold,
        List.of(new ReservationService.ReservationItemCmd(103L, 703L, start, end, new BigDecimal("3000.00"), Set.of())));
    assertEquals(1, service.expireOverdueReservations(10));
    assertEquals("EXPIRED", service.findReservation(10L, overdue.reservationId()).orElseThrow().reservation().status());
    assertEquals("HELD", service.findReservation(10L, active.reservationId()).orElseThrow().reservation().status());
  }
}
