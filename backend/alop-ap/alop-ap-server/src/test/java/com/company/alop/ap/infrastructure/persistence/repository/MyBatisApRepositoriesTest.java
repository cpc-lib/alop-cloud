package com.company.alop.ap.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.api.enums.PaymentRequestStatus;
import com.company.alop.ap.api.enums.PayoutStatus;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.model.PayableAvailability;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import com.company.alop.ap.domain.payout.PayoutOrder;
import com.company.alop.ap.infrastructure.persistence.mapper.ApDomainMapper;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * H2 MySQL-mode integration test verifying {@link MyBatisPayableRepository},
 * {@link MyBatisPaymentRequestRepository}, and {@link MyBatisPayoutOrderRepository}
 * against the Flyway AP schema and extension DDLs.
 */
class MyBatisApRepositoriesTest {
  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private SqlSessionFactory sqlSessionFactory;
  private AtomicLong idSeq;

  @BeforeEach
  void setUp() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL(
        "jdbc:h2:mem:ap_repo_"
            + UUID.randomUUID().toString().replace("-", "")
            + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");

    Path repoRoot = locateRepoRoot();
    executeSqlScript(ds, repoRoot.resolve("spec/alop-v7.0/03-database/flyway/ap/V1__init.sql"));
    executeSqlScript(
        ds, repoRoot.resolve("backend/alop-ap/alop-ap-server/src/main/resources/db/extensions/V100__sales_ap_extension.sql"));
    executeSqlScript(
        ds, repoRoot.resolve("backend/alop-ap/alop-ap-server/src/main/resources/db/extensions/V101__ap_payout_order_extension.sql"));

    sqlSessionFactory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(ApDomainMapper.class), List.of("mapper/ApDomainMapper.xml"));
    idSeq = new AtomicLong(1000L);
  }

  @Test
  void payableRepositorySupportsCrudSourceIdempotencyOptimisticCasAndTenantIsolation() {
    MyBatisPayableRepository repo = new MyBatisPayableRepository(sqlSessionFactory, CLOCK);

    Payable p1 = Payable.open(
        101L, 10L, "AP-101", 500L, "OWNER_SETTLEMENT", 9001L,
        new Money(new BigDecimal("1000.00"), "CNY"), LocalDate.of(2026, 12, 31));
    assertTrue(repo.save(p1, 0));

    // Source uniqueness enforced by V100 uk_payable_source within same tenant
    Payable duplicateSource = Payable.open(
        102L, 10L, "AP-102", 500L, "OWNER_SETTLEMENT", 9001L,
        new Money(new BigDecimal("500.00"), "CNY"), LocalDate.of(2026, 12, 31));
    assertFalse(repo.save(duplicateSource, 0));

    // Same source allowed in different tenant
    Payable otherTenant = Payable.open(
        103L, 20L, "AP-101", 500L, "OWNER_SETTLEMENT", 9001L,
        new Money(new BigDecimal("800.00"), "CNY"), LocalDate.of(2026, 12, 31));
    assertTrue(repo.save(otherTenant, 0));

    // Tenant isolation on reads
    assertTrue(repo.findById(10L, 101L).isPresent());
    assertTrue(repo.findById(20L, 101L).isEmpty());
    assertEquals(101L, repo.findBySource(10L, "OWNER_SETTLEMENT", 9001L).orElseThrow().id());
    assertEquals(103L, repo.findBySource(20L, "OWNER_SETTLEMENT", 9001L).orElseThrow().id());

    // Optimistic CAS update (0 -> 1)
    Payable loaded = repo.findById(10L, 101L).orElseThrow();
    loaded.recordPayout(new Money(new BigDecimal("400.00"), "CNY"));
    assertTrue(repo.save(loaded, 0));

    // Stale CAS fails
    assertFalse(repo.save(loaded, 0));

    Payable afterPayout = repo.findById(10L, 101L).orElseThrow();
    assertEquals(PayableStatus.PARTIALLY_PAID, afterPayout.status());
    assertEquals(new BigDecimal("400.00"), afterPayout.paidAmount().amount());
    assertEquals(new BigDecimal("600.00"), afterPayout.outstandingAmount().amount());
    assertEquals(1, afterPayout.version());

    // Adjustment CAS (1 -> 2)
    afterPayout.adjust(new Money(new BigDecimal("100.00"), "CNY"));
    assertTrue(repo.save(afterPayout, 1));
    Payable afterAdjust = repo.findById(10L, 101L).orElseThrow();
    assertEquals(new BigDecimal("1100.00"), afterAdjust.payableAmount().amount());
    assertEquals(new BigDecimal("700.00"), afterAdjust.outstandingAmount().amount());
    assertEquals(2, afterAdjust.version());

    // Wrong tenant cannot update payable 101
    Payable spoofed = Payable.restore(
        101L, 20L, "AP-101", 500L, "OWNER_SETTLEMENT", 9001L,
        new Money(new BigDecimal("1000.00"), "CNY"),
        new Money(BigDecimal.ZERO, "CNY"),
        new Money(BigDecimal.ZERO, "CNY"),
        LocalDate.of(2026, 12, 31),
        PayableStatus.CANCELLED,
        2);
    assertFalse(repo.save(spoofed, 2));
    assertEquals(PayableStatus.PARTIALLY_PAID, repo.findById(10L, 101L).orElseThrow().status());
  }

  @Test
  void paymentRequestRepositorySupportsItemsActiveOverlapCasAndTenantIsolation() {
    MyBatisPaymentRequestRepository repo =
        new MyBatisPaymentRequestRepository(sqlSessionFactory, idSeq::incrementAndGet, CLOCK);

    PaymentRequest request = PaymentRequest.draft(
        201L, 10L, "PR-201", 500L,
        new Money(new BigDecimal("1000.00"), "CNY"),
        List.of(
            new PaymentRequestItem(101L, new Money(new BigDecimal("600.00"), "CNY")),
            new PaymentRequestItem(102L, new Money(new BigDecimal("400.00"), "CNY"))));
    assertTrue(repo.save(request, 0));

    // Tenant isolation
    assertTrue(repo.findById(10L, 201L).isPresent());
    assertTrue(repo.findById(20L, 201L).isEmpty());
    PaymentRequest loaded = repo.findById(10L, 201L).orElseThrow();
    assertEquals(2, loaded.items().size());
    assertEquals(PaymentRequestStatus.DRAFT, loaded.status());
    assertEquals(0, loaded.version());

    // DRAFT is not active
    assertFalse(repo.hasActiveRequestForPayable(10L, 101L));

    // Submit -> PENDING_APPROVAL (active for tenant 10, not tenant 20)
    List<PayableAvailability> availabilities = List.of(
        new PayableAvailability(101L, 500L, new Money(new BigDecimal("600.00"), "CNY"), PayableStatus.OPEN),
        new PayableAvailability(102L, 500L, new Money(new BigDecimal("400.00"), "CNY"), PayableStatus.OPEN));
    loaded.submit(availabilities, Set.of());
    assertTrue(repo.save(loaded, 0));
    assertFalse(repo.save(loaded, 0)); // stale CAS

    assertTrue(repo.hasActiveRequestForPayable(10L, 101L));
    assertTrue(repo.hasActiveRequestForPayable(10L, 102L));
    assertFalse(repo.hasActiveRequestForPayable(20L, 101L));

    // Approve -> BEGIN_PROCESSING -> UNKNOWN -> RESOLVE_SUCCESS
    PaymentRequest pending = repo.findById(10L, 201L).orElseThrow();
    pending.approve("wf-001");
    assertTrue(repo.save(pending, 1));
    assertEquals(2, repo.findById(10L, 201L).orElseThrow().version());

    PaymentRequest approved = repo.findById(10L, 201L).orElseThrow();
    approved.beginProcessing(availabilities);
    assertTrue(repo.save(approved, 2));

    PaymentRequest processing = repo.findById(10L, 201L).orElseThrow();
    processing.markUnknown();
    assertTrue(repo.save(processing, 3));
    assertTrue(repo.hasActiveRequestForPayable(10L, 101L));

    PaymentRequest unknown = repo.findById(10L, 201L).orElseThrow();
    unknown.resolveSuccess();
    assertTrue(repo.save(unknown, 4));
    assertEquals(PaymentRequestStatus.SUCCESS, repo.findById(10L, 201L).orElseThrow().status());
    assertFalse(repo.hasActiveRequestForPayable(10L, 101L));
  }

  @Test
  void payoutOrderRepositorySupportsCrudUnknownFlowCasAndTenantIsolation() {
    MyBatisPayoutOrderRepository unbound =
        new MyBatisPayoutOrderRepository(sqlSessionFactory, null, idSeq::incrementAndGet, CLOCK);
    MyBatisPayoutOrderRepository tenant10Repo =
        new MyBatisPayoutOrderRepository(sqlSessionFactory, 10L, idSeq::incrementAndGet, CLOCK);

    PayoutOrder order = PayoutOrder.initiated(
        "PO-301", 201L, "BANK_TRANSFER", "PROV-301",
        new Money(new BigDecimal("1000.00"), "CNY"));
    order.startProcessing(); // version = 1

    // Unbound 2-arg save fails fast
    assertThrows(UnsupportedOperationException.class, () -> unbound.save(order, 0));

    // Bound tenant 10 insert succeeds with initial version 1
    assertTrue(tenant10Repo.save(order, 0));
    assertFalse(tenant10Repo.save(order, 0)); // duplicate provider_request_no rejected

    // Same provider_request_no allowed for tenant 20
    PayoutOrder otherTenantOrder = PayoutOrder.initiated(
        "PO-301", 201L, "BANK_TRANSFER", "PROV-301",
        new Money(new BigDecimal("500.00"), "CNY"));
    assertTrue(unbound.save(20L, otherTenantOrder, 0));

    // Tenant isolation on lookups
    PayoutOrder t10Loaded = unbound.findByProviderRequestNo(10L, "PROV-301").orElseThrow();
    assertEquals(new BigDecimal("1000.00"), t10Loaded.amount().amount());
    assertEquals(PayoutStatus.PROCESSING, t10Loaded.status());
    assertEquals(1, t10Loaded.version());
    assertEquals("PO-301", unbound.findByRequestId(10L, 201L).orElseThrow().payoutNo());
    assertEquals(new BigDecimal("500.00"), unbound.findByProviderRequestNo(20L, "PROV-301").orElseThrow().amount().amount());
    assertTrue(unbound.findByProviderRequestNo(30L, "PROV-301").isEmpty());

    // UNKNOWN -> query -> resolveSuccess
    t10Loaded.markUnknown(NOW);
    assertTrue(tenant10Repo.save(t10Loaded, 1));
    assertFalse(tenant10Repo.save(t10Loaded, 1)); // stale CAS

    PayoutOrder unknown = tenant10Repo.findByProviderRequestNo(10L, "PROV-301").orElseThrow();
    assertEquals(PayoutStatus.UNKNOWN, unknown.status());
    assertTrue(unknown.reservationHeld());
    assertEquals(NOW, unknown.unknownSince());

    Instant queriedAt = NOW.plusSeconds(30);
    unknown.recordProviderQuery(queriedAt);
    assertTrue(tenant10Repo.save(unknown, 2));

    PayoutOrder queried = tenant10Repo.findByProviderRequestNo(10L, "PROV-301").orElseThrow();
    assertEquals(1, queried.queryCount());
    assertEquals(queriedAt, queried.lastQueryAt());

    Instant resolvedAt = NOW.plusSeconds(60);
    queried.resolveSuccess("BANK-TRADE-99", resolvedAt);
    assertTrue(tenant10Repo.save(queried, 3));

    PayoutOrder resolved = tenant10Repo.findByProviderRequestNo(10L, "PROV-301").orElseThrow();
    assertEquals(PayoutStatus.SUCCESS, resolved.status());
    assertEquals("SUCCESS", resolved.providerStatus());
    assertFalse(resolved.reservationHeld());
    assertEquals(4, resolved.version());
  }

  private static Path locateRepoRoot() {
    Path current = Path.of("").toAbsolutePath().normalize();
    while (current != null) {
      if (Files.isRegularFile(current.resolve("spec/alop-v7.0/03-database/flyway/ap/V1__init.sql"))) {
        return current;
      }
      current = current.getParent();
    }
    throw new IllegalStateException("Could not locate repository root containing spec/alop-v7.0/");
  }

  private static void executeSqlScript(JdbcDataSource ds, Path scriptPath) throws Exception {
    String sql = Files.readString(scriptPath, StandardCharsets.UTF_8);
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      for (String rawStatement : sql.split(";")) {
        String trimmed = rawStatement.strip();
        if (!trimmed.isEmpty()) {
          st.execute(trimmed);
        }
      }
    }
  }
}
