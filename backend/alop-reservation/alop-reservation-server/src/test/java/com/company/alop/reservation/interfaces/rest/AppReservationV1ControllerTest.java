package com.company.alop.reservation.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.reservation.application.service.ReservationService;
import com.company.alop.reservation.infrastructure.client.AssetVerificationClient;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppReservationV1ControllerTest {

  @Test
  void createsListsAndCancelsAppReservation() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_resv_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE resource_schedule_guard (tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, schedule_version BIGINT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL, PRIMARY KEY(tenant_id,resource_unit_id))");
      st.execute("CREATE TABLE resource_occupancy (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, occupancy_type VARCHAR(32) NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NULL, quotation_version_id BIGINT NOT NULL, hold_expire_at TIMESTAMP NOT NULL, deposit_required TINYINT NOT NULL DEFAULT 0, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deposit_paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, converted_agreement_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reservation_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, quoted_price DECIMAL(18,2) NOT NULL)");
    }

    ReservationService service = new ReservationService(ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());
    AssetVerificationClient stubAssetClient = (tenantId, items) -> items.stream()
        .map(it -> new ReservationService.ReservationItemCmd(
            it.resourceUnitId(), it.offeringId(), it.startTime(), it.endTime(),
            new BigDecimal("5555.00"), it.resourceUnitId() == 103L ? Set.of(104L) : Set.of()))
        .toList();
    AppReservationV1Controller controller = new AppReservationV1Controller(service, stubAssetClient);

    TenantContext t10 = new TenantContext(10L, 100L, 501L);
    TenantContext otherSameTenant = new TenantContext(10L, 101L, 999L);
    ResponseEntity<Map<String, Object>> created = controller.create(
        t10,
        new AppReservationV1Controller.AppCreateReservationReq(
            "RES-APP-01", 501L, 601L, 60,
            List.of(new ReservationService.ReservationItemCmd(
                101L, 701L, Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2026-12-25T00:00:00Z"),
                new BigDecimal("5000.00"), Set.of()))),
        "t1");
    assertEquals(HttpStatus.OK, created.getStatusCode());
    ReservationService.ReservationResult rr = (ReservationService.ReservationResult) created.getBody().get("data");
    assertEquals("HELD", rr.status());

    ResponseEntity<Map<String, Object>> mine = controller.listMine(t10, "t2");
    assertEquals(HttpStatus.OK, mine.getStatusCode());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> list = (List<Map<String, Object>>) mine.getBody().get("data");
    assertEquals(1, list.size());

    // Same-tenant different customer MUST NOT list or cancel another customer's reservation
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> otherMine = (List<Map<String, Object>>) controller.listMine(otherSameTenant, "t2b").getBody().get("data");
    assertEquals(0, otherMine.size());
    assertEquals(HttpStatus.NOT_FOUND, controller.cancelMine(
        otherSameTenant, rr.reservationId(), new AppReservationV1Controller.AppCancelReq("idor", 0), "t2c").getStatusCode());

    ResponseEntity<Map<String, Object>> cancelled = controller.cancelMine(
        t10, rr.reservationId(), new AppReservationV1Controller.AppCancelReq("changed mind", 0), "t3");
    assertEquals(HttpStatus.OK, cancelled.getStatusCode());

    // P0 regression: unbounded holdMinutes must be rejected with 400
    assertEquals(HttpStatus.BAD_REQUEST, controller.create(
        t10,
        new AppReservationV1Controller.AppCreateReservationReq(
            "RES-BAD-HOLD", 501L, 601L, AppReservationV1Controller.MAX_HOLD_MINUTES + 1,
            List.of(new ReservationService.ReservationItemCmd(
                102L, 701L, Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2026-12-25T00:00:00Z"),
                new BigDecimal("1.00"), Set.of(999L)))),
        "t4").getStatusCode());
    assertEquals(HttpStatus.BAD_REQUEST, controller.create(
        t10,
        new AppReservationV1Controller.AppCreateReservationReq(
            "RES-ZERO-HOLD", 501L, 601L, 0,
            List.of(new ReservationService.ReservationItemCmd(
                102L, 701L, Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2026-12-25T00:00:00Z"),
                new BigDecimal("1.00"), Set.of()))),
        "t5").getStatusCode());

    // P0 regression: client-supplied quotedPrice and conflictPeerResourceIds are overridden by AssetVerificationClient
    ResponseEntity<Map<String, Object>> sanitized = controller.create(
        t10,
        new AppReservationV1Controller.AppCreateReservationReq(
            "RES-SPOOF-PRICE", 501L, 601L, 30,
            List.of(new ReservationService.ReservationItemCmd(
                103L, 701L, Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2026-12-25T00:00:00Z"),
                new BigDecimal("0.01"), Set.of()))),
        "t6");
    assertEquals(HttpStatus.OK, sanitized.getStatusCode());
    ReservationService.ReservationResult srr = (ReservationService.ReservationResult) sanitized.getBody().get("data");
    ReservationService.ReservationDetail sDetail = service.findReservation(10L, srr.reservationId()).orElseThrow();
    assertEquals(0, new BigDecimal("5555.00").compareTo(sDetail.items().get(0).quotedPrice()));
    // Verify authoritative conflict peer 104 was guarded via CAS bump in resource_schedule_guard (not client empty set)
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT schedule_version FROM resource_schedule_guard WHERE tenant_id = 10 AND resource_unit_id = 104")) {
      rs.next();
      assertEquals(1L, rs.getLong(1));
    }

    // Fail-closed: unconfigured AssetVerificationClient returns 503 instead of accepting unverified price/peers
    AppReservationV1Controller failClosed = new AppReservationV1Controller(service);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failClosed.create(
        t10,
        new AppReservationV1Controller.AppCreateReservationReq(
            "RES-NO-ASSET", 501L, 601L, 30,
            List.of(new ReservationService.ReservationItemCmd(
                105L, 701L, Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2026-12-25T00:00:00Z"),
                new BigDecimal("100.00"), Set.of()))),
        "t7").getStatusCode());
  }
}
