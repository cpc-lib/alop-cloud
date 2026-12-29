package cc.ivera.alop.reservation.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.reservation.api.dto.ReservationDto;
import cc.ivera.alop.reservation.api.dto.ReservationEventPayload;
import cc.ivera.alop.reservation.api.enums.ReservationStatus;
import cc.ivera.alop.reservation.api.event.ReservationEventType;
import cc.ivera.alop.reservation.application.assembler.ReservationAssembler;
import cc.ivera.alop.reservation.application.command.ReservationCommands;
import cc.ivera.alop.reservation.application.saga.CommitReservationSaga;
import cc.ivera.alop.reservation.application.service.ReservationService;
import cc.ivera.alop.reservation.domain.event.ReservationEvent;
import cc.ivera.alop.reservation.domain.service.ReservationConflictDomainService;
import cc.ivera.alop.reservation.infrastructure.integration.ConflictGroupProjectionStore;
import cc.ivera.alop.reservation.interfaces.internal.ReservationInternalFacade;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ReservationSagaAndAssemblerTest {

  private static final Instant T0 = Instant.parse("2027-01-15T00:00:00Z");

  private static JdbcDataSource newH2DataSource() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         InputStream in = ReservationSagaAndAssemblerTest.class
             .getResourceAsStream("/db/extensions/V100__durable_saga_tables.sql")) {
      st.execute("CREATE TABLE resource_schedule_guard (tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, schedule_version BIGINT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL, PRIMARY KEY(tenant_id,resource_unit_id))");
      st.execute("CREATE TABLE resource_occupancy (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, occupancy_type VARCHAR(32) NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NULL, quotation_version_id BIGINT NOT NULL, hold_expire_at TIMESTAMP NOT NULL, deposit_required TINYINT NOT NULL DEFAULT 0, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deposit_paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, converted_agreement_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reservation_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, quoted_price DECIMAL(18,2) NOT NULL)");
      for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    return ds;
  }

  @Test
  void sagaHandlesConflictRejectionCommitAndReleaseCompensation() throws Exception {
    JdbcDataSource ds = newH2DataSource();
    AtomicLong ids = new AtomicLong(2000L);
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    ReservationService service = new ReservationService(ds, ids::incrementAndGet, clock);
    JdbcSagaStore store = new JdbcSagaStore(ids::incrementAndGet, clock);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(store, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), clock);
    CommitReservationSaga saga = new CommitReservationSaga(service, ds, store, executor);

    Instant start = Instant.parse("2027-02-01T00:00:00Z");
    Instant end = Instant.parse("2027-02-05T00:00:00Z");
    Instant expire = Instant.parse("2027-01-31T00:00:00Z");

    ReservationService.ReservationResult created = service.createReservation(
        10L, "RES-SAGA-1", 501L, 601L, expire,
        List.of(new ReservationService.ReservationItemCmd(
            101L, 701L, start, end, new BigDecimal("8800.00"), Set.of())));

    var commitCmd = new ReservationCommands.CommitReservationCommand(
        10L, created.reservationId(), 9001L, "saga-req-0001");

    // 1. Authoritative conflict check fails -> persists RETRY_WAIT without modifying reservation
    CommitReservationSaga.SagaResult rejected = saga.execute(commitCmd, 0, () -> false);
    assertEquals(CommitReservationSaga.Outcome.CONFLICT_REJECTED, rejected.outcome());
    assertEquals(SagaStatus.RETRY_WAIT, saga.findSaga(10L, "saga-req-0001").orElseThrow().status());

    // 2. Authoritative check passes -> committed durably
    CommitReservationSaga.SagaResult committed = saga.execute(commitCmd, 0, () -> true);
    assertEquals(CommitReservationSaga.Outcome.COMMITTED, committed.outcome());
    assertEquals("COMMITTED", committed.status());
    assertEquals(SagaStatus.COMPLETED, saga.findSaga(10L, "saga-req-0001").orElseThrow().status());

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

    // 5. Compensating release transitions committed reservation to RELEASED and saga to COMPENSATED
    var releaseCmd = new ReservationCommands.ReleaseCommittedReservationCommand(
        10L, created.reservationId(), "comp-req-0001");
    CommitReservationSaga.SagaResult released =
        saga.compensate(releaseCmd, "saga-req-0001", 9001L, 1);
    assertEquals(CommitReservationSaga.Outcome.RELEASED_COMPENSATED, released.outcome());
    assertEquals("RELEASED", released.status());
    assertEquals(SagaStatus.COMPENSATED, saga.findSaga(10L, "saga-req-0001").orElseThrow().status());
  }

  @Test
  void sagaRecoveryJobDrivesRetryWaitAndUnknownParksWithLeaseExclusion() throws Exception {
    JdbcDataSource ds = newH2DataSource();
    AtomicLong ids = new AtomicLong(4000L);
    List<String> alerts = new ArrayList<>();
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    ReservationService service = new ReservationService(ds, ids::incrementAndGet, clock);
    JdbcSagaStore store = new JdbcSagaStore(ids::incrementAndGet, clock);
    DurableSagaExecutor executor = new DurableSagaExecutor(
        store, new SagaRetryPolicy(10, 3), (s, r) -> alerts.add(s.sagaKey() + ":" + r), clock);
    CommitReservationSaga saga = new CommitReservationSaga(service, ds, store, executor);

    Instant start = Instant.parse("2027-02-10T00:00:00Z");
    Instant end = Instant.parse("2027-02-15T00:00:00Z");
    Instant expire = Instant.parse("2027-02-09T00:00:00Z");

    ReservationService.ReservationResult r1 = service.createReservation(
        10L, "RES-REC-1", 501L, 601L, expire,
        List.of(new ReservationService.ReservationItemCmd(
            102L, 701L, start, end, new BigDecimal("5000.00"), Set.of())));
    ReservationService.ReservationResult r2 = service.createReservation(
        10L, "RES-REC-2", 502L, 602L, expire,
        List.of(new ReservationService.ReservationItemCmd(
            103L, 701L, start, end, new BigDecimal("5000.00"), Set.of())));

    // 1. UNKNOWN probe parks in MANUAL_INTERVENTION + alert with zero blind retry.
    CommitReservationSaga.SagaResult unknown = saga.executeWithProbe(
        new ReservationCommands.CommitReservationCommand(10L, r2.reservationId(), 9002L, "req-unknown"),
        0,
        () -> CommitReservationSaga.ConflictCheckOutcome.UNKNOWN);
    assertEquals(CommitReservationSaga.Outcome.MANUAL_INTERVENTION, unknown.outcome());
    assertEquals(1, alerts.size());

    // 2. RETRY_WAIT saga is recovered via SagaRecoveryJob after lease expiry.
    saga.execute(
        new ReservationCommands.CommitReservationCommand(10L, r1.reservationId(), 9003L, "req-rec-0001"),
        0, () -> false);

    try (Connection conn = ds.getConnection()) {
      assertEquals(1, store.claimDue(conn, "worker-a", T0.plusSeconds(20), T0.plusSeconds(80), 10).size());
      assertTrue(store.claimDue(conn, "worker-b", T0.plusSeconds(30), T0.plusSeconds(90), 10).isEmpty());

      SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
          store,
          new DurableSagaExecutor(store, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
              Clock.fixed(T0.plusSeconds(95), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(saga.recoveryDefinition(() -> CommitReservationSaga.ConflictCheckOutcome.CLEAR)),
          SagaAlertSink.noop(),
          Clock.fixed(T0.plusSeconds(95), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(1, outcome.claimed());
      assertEquals(1, outcome.driven());
    }

    assertEquals(SagaStatus.COMPLETED, saga.findSaga(10L, "req-rec-0001").orElseThrow().status());
    assertEquals(SagaStatus.MANUAL_INTERVENTION, saga.findSaga(10L, "req-unknown").orElseThrow().status());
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
