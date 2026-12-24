package com.company.alop.reservation.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.reservation.api.dto.ReservationDto;
import com.company.alop.reservation.api.dto.ReservationEventPayload;
import com.company.alop.reservation.api.enums.ReservationStatus;
import com.company.alop.reservation.api.event.ReservationEventType;
import com.company.alop.reservation.application.assembler.ReservationAssembler;
import com.company.alop.reservation.application.command.ReservationCommands;
import com.company.alop.reservation.application.saga.CommitReservationSaga;
import com.company.alop.reservation.application.service.ReservationService;
import com.company.alop.reservation.domain.event.ReservationEvent;
import com.company.alop.reservation.domain.service.ReservationConflictDomainService;
import com.company.alop.reservation.infrastructure.integration.ConflictGroupProjectionStore;
import com.company.alop.reservation.interfaces.internal.ReservationInternalFacade;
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

class ReservationSagaAndAssemblerTest {

  private static JdbcDataSource newH2DataSource() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE resource_schedule_guard (tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, schedule_version BIGINT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL, PRIMARY KEY(tenant_id,resource_unit_id))");
      st.execute("CREATE TABLE resource_occupancy (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, occupancy_type VARCHAR(32) NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NULL, quotation_version_id BIGINT NOT NULL, hold_expire_at TIMESTAMP NOT NULL, deposit_required TINYINT NOT NULL DEFAULT 0, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deposit_paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, converted_agreement_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reservation_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, quoted_price DECIMAL(18,2) NOT NULL)");
    }
    return ds;
  }

  @Test
  void sagaHandlesConflictRejectionCommitAndReleaseCompensation() throws Exception {
    JdbcDataSource ds = newH2DataSource();
    AtomicLong ids = new AtomicLong(2000L);
    ReservationService service = new ReservationService(ds, ids::incrementAndGet, Clock.systemUTC());
    CommitReservationSaga saga = new CommitReservationSaga(service);

    Instant start = Instant.parse("2027-02-01T00:00:00Z");
    Instant end = Instant.parse("2027-02-05T00:00:00Z");
    Instant expire = Instant.parse("2027-01-31T00:00:00Z");

    ReservationService.ReservationResult created = service.createReservation(
        10L, "RES-SAGA-1", 501L, 601L, expire,
        List.of(new ReservationService.ReservationItemCmd(
            101L, 701L, start, end, new BigDecimal("8800.00"), Set.of())));

    var commitCmd = new ReservationCommands.CommitReservationCommand(
        10L, created.reservationId(), 9001L, "saga-req-0001");

    // 1. Authoritative conflict check fails -> rejected cleanly without modifying DB
    CommitReservationSaga.SagaResult rejected = saga.execute(commitCmd, 0, () -> false);
    assertEquals(CommitReservationSaga.Outcome.CONFLICT_REJECTED, rejected.outcome());

    // 2. Authoritative check passes -> committed
    CommitReservationSaga.SagaResult committed = saga.execute(commitCmd, 0, () -> true);
    assertEquals(CommitReservationSaga.Outcome.COMMITTED, committed.outcome());
    assertEquals("COMMITTED", committed.status());

    // 3. Assembler converts persisted COMMITTED detail to DTO with CONVERTED status
    ReservationDto dto = ReservationAssembler.toDto(
        10L, service.findReservation(10L, created.reservationId()).orElseThrow());
    assertEquals(ReservationStatus.CONVERTED, dto.status());
    assertEquals(9001L, dto.convertedAgreementId());
    assertEquals(1, dto.items().size());

    // 4. Tenant B cannot see tenant A's reservation via internal facade
    var facade = new ReservationInternalFacade(
        service, new ConflictGroupProjectionStore(), new ReservationConflictDomainService());
    assertTrue(facade.findById(20L, created.reservationId()).isEmpty());
    assertTrue(facade.findById(10L, created.reservationId()).isPresent());

    // 5. Compensating release transitions committed reservation to RELEASED
    var releaseCmd = new ReservationCommands.ReleaseCommittedReservationCommand(
        10L, created.reservationId(), "comp-req-0001");
    CommitReservationSaga.SagaResult released = saga.compensate(releaseCmd, 9001L, 1);
    assertEquals(CommitReservationSaga.Outcome.RELEASED_COMPENSATED, released.outcome());
    assertEquals("RELEASED", released.status());
  }

  @Test
  void assemblerMapsDomainEventToPayload() {
    Instant now = Instant.parse("2027-02-01T10:00:00Z");
    ReservationEvent event = new ReservationEvent(
        "evt-1", 10L, 100L, 2, ReservationEventType.RESERVATION_CONVERTED, now);

    ReservationEventPayload payload = ReservationAssembler.toEventPayload(event, "RES-100", 9001L);
    assertEquals("evt-1", payload.eventId());
    assertEquals(ReservationEventType.RESERVATION_CONVERTED, payload.eventType());
    assertEquals(9001L, payload.agreementId());
  }
}
