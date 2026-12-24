package com.company.alop.reservation.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.reservation.api.dto.ReservationEventPayload;
import com.company.alop.reservation.api.enums.ReservationStatus;
import com.company.alop.reservation.api.event.ReservationEventType;
import com.company.alop.reservation.domain.reservation.Reservation;
import com.company.alop.reservation.domain.scheduleguard.ResourceScheduleGuard;
import com.company.alop.reservation.infrastructure.integration.ConflictGroupProjectionStore;
import com.company.alop.reservation.infrastructure.mq.ReservationEventPublisher;
import com.company.alop.reservation.infrastructure.mq.ReservationOutboxEvent;
import com.company.alop.reservation.infrastructure.persistence.converter.ReservationPersistenceConverter;
import com.company.alop.reservation.infrastructure.persistence.entity.ReservationEntity;
import com.company.alop.reservation.infrastructure.persistence.entity.ReservationItemEntity;
import com.company.alop.reservation.infrastructure.persistence.mapper.ReservationMapper;
import com.company.alop.reservation.infrastructure.persistence.repository.MyBatisReservationRepository;
import com.company.alop.reservation.infrastructure.persistence.repository.MyBatisResourceScheduleGuardRepository;
import com.company.alop.reservation.interfaces.mq.ConflictGroupEventConsumer;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ReservationInfrastructureAndMqTest {

  private static final Instant START = Instant.parse("2027-03-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-03-05T00:00:00Z");

  @Test
  void conflictGroupConsumerMaintainsTenantIsolatedProjectionIdempotently() {
    var store = new ConflictGroupProjectionStore();
    var consumer = new ConflictGroupEventConsumer(store);

    var created = new ConflictGroupEventConsumer.ConflictGroupEvent(
        "evt-cg-1", 10L, 50L, ConflictGroupEventConsumer.EventType.CREATED, Set.of(100L, 101L, 102L));
    assertTrue(consumer.onEvent(created));
    // Duplicate event skipped idempotently
    assertFalse(consumer.onEvent(created));

    assertEquals(Set.of(101L, 102L), store.findPeerResourceIds(10L, 100L));
    // Tenant B is isolated
    assertTrue(store.findPeerResourceIds(20L, 100L).isEmpty());

    // Members updated
    var updated = new ConflictGroupEventConsumer.ConflictGroupEvent(
        "evt-cg-2", 10L, 50L, ConflictGroupEventConsumer.EventType.MEMBERS_UPDATED, Set.of(100L, 103L));
    assertTrue(consumer.onEvent(updated));
    assertEquals(Set.of(103L), store.findPeerResourceIds(10L, 100L));

    // Group dissolved
    var dissolved = new ConflictGroupEventConsumer.ConflictGroupEvent(
        "evt-cg-3", 10L, 50L, ConflictGroupEventConsumer.EventType.DISSOLVED, Set.of());
    assertTrue(consumer.onEvent(dissolved));
    assertTrue(store.findPeerResourceIds(10L, 100L).isEmpty());
  }

  @Test
  void eventPublisherMapsCanonicalRoutingKeys() {
    var payload = new ReservationEventPayload(
        "evt-9", ReservationEventType.RESERVATION_EXPIRED, 10L, 555L, "RES-555", 1, null, START);
    ReservationOutboxEvent outbox = ReservationEventPublisher.toOutboxEvent(payload, START);

    assertEquals(ReservationEventPublisher.ROUTING_EXPIRED, outbox.routingKey());
    var publisher = new ReservationEventPublisher.InMemoryPublisher();
    publisher.publish(outbox);
    assertEquals(1, publisher.events().size());
  }

  @Test
  void persistenceConverterRoundTripsEntitiesAndGuardsInUtc() {
    ReservationEntity entity = new ReservationEntity(
        1L, 10L, "RES-CONV", 20L, 30L,
        LocalDateTime.ofInstant(START, ZoneOffset.UTC),
        false, BigDecimal.ZERO, BigDecimal.ZERO,
        "COMMITTED", 99L, 2,
        LocalDateTime.ofInstant(START, ZoneOffset.UTC),
        LocalDateTime.ofInstant(START, ZoneOffset.UTC));
    ReservationItemEntity item = new ReservationItemEntity(
        2L, 10L, 1L, 101L, 701L,
        LocalDateTime.ofInstant(START, ZoneOffset.UTC),
        LocalDateTime.ofInstant(END, ZoneOffset.UTC),
        new BigDecimal("1000.00"));

    Reservation domain = ReservationPersistenceConverter.toDomain(entity, List.of(item));
    assertEquals(ReservationStatus.CONVERTED, domain.status());
    assertEquals(99L, domain.convertedAgreementId());
    assertEquals(START, domain.items().get(0).slot().start());

    var guard = new ResourceScheduleGuard(10L, 101L, 4L);
    var guardEntity = ReservationPersistenceConverter.toGuardEntity(guard, START);
    assertEquals(4L, ReservationPersistenceConverter.toDomainGuard(guardEntity).scheduleVersion());
  }

  @Test
  void mybatisRepositoriesEnforceTenantIsolationAndSortedCasGuards() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:repo_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE resource_schedule_guard (tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, schedule_version BIGINT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL, PRIMARY KEY(tenant_id,resource_unit_id))");
      st.execute("CREATE TABLE reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, opportunity_id BIGINT NULL, quotation_version_id BIGINT NOT NULL, hold_expire_at TIMESTAMP NOT NULL, deposit_required TINYINT NOT NULL DEFAULT 0, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deposit_paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, converted_agreement_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE reservation_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, quoted_price DECIMAL(18,2) NOT NULL)");
    }

    SqlSessionFactory ssf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(ReservationMapper.class), List.of("mapper/ReservationMapper.xml"));
    Clock clock = Clock.fixed(START, ZoneOffset.UTC);

    var guardRepo = new MyBatisResourceScheduleGuardRepository(ssf, clock);
    try (SqlSession session = ssf.openSession(true)) {
      ReservationMapper m = session.getMapper(ReservationMapper.class);
      LocalDateTime now = LocalDateTime.ofInstant(START, ZoneOffset.UTC);
      m.insertGuard(10L, 300L, now);
      m.insertGuard(10L, 100L, now);
    }

    List<ResourceScheduleGuard> sorted = guardRepo.findAllSorted(10L, List.of(300L, 100L, 300L));
    assertEquals(List.of(100L, 300L), sorted.stream().map(ResourceScheduleGuard::resourceUnitId).toList());
    assertTrue(guardRepo.bumpVersionCas(10L, 100L, 0L));
    assertFalse(guardRepo.bumpVersionCas(10L, 100L, 0L));
    assertTrue(guardRepo.find(20L, 100L).isEmpty());

    var resRepo = new MyBatisReservationRepository(ssf, clock);
    var reservation = Reservation.pending(501L, 10L, "RES-REPO-1", 20L, 30L);
    resRepo.save(reservation);
    try (SqlSession session = ssf.openSession(true)) {
      session.getMapper(ReservationMapper.class).insertReservationItem(
          601L, 10L, 501L, 100L, 701L,
          LocalDateTime.ofInstant(START, ZoneOffset.UTC),
          LocalDateTime.ofInstant(END, ZoneOffset.UTC),
          new BigDecimal("1200.00"));
    }
    assertTrue(resRepo.existsByReservationNo(10L, "RES-REPO-1"));
    assertFalse(resRepo.existsByReservationNo(20L, "RES-REPO-1"));
  }
}
