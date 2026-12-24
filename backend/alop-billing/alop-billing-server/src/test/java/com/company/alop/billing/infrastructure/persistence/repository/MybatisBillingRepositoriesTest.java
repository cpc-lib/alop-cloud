package com.company.alop.billing.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.billing.api.enums.BillStatus;
import com.company.alop.billing.api.enums.BillingPlanStatus;
import com.company.alop.billing.api.enums.ChargeType;
import com.company.alop.billing.api.enums.TariffPricingMode;
import com.company.alop.billing.domain.bill.Bill;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.domain.billingplan.BillingPlan;
import com.company.alop.billing.domain.tariff.TariffTier;
import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MybatisBillingRepositoriesTest {

  private static final long TENANT_A = 1001L;
  private static final long TENANT_B = 2002L;
  private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private JdbcDataSource dataSource;
  private MybatisBillRepository billRepository;
  private MybatisBillingPlanRepository billingPlanRepository;
  private MybatisUtilityTariffPlanRepository tariffPlanRepository;

  @BeforeEach
  void setUp() throws Exception {
    dataSource = new JdbcDataSource();
    dataSource.setURL(
        "jdbc:h2:mem:billing_dom_" + UUID.randomUUID().toString().replace("-", "")
            + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE,YEAR,MONTH,DAY;DB_CLOSE_DELAY=-1");

    Path specDir = resolveSpecBillingFlywayDir();
    try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
      executeSqlFile(stmt, specDir.resolve("V1__init.sql"));
      executeSqlFile(stmt, specDir.resolve("V2__utility_property_parking_billing.sql"));
      executeSqlFile(stmt, specDir.resolve("V3__utility_usage_period.sql"));
      Path extSql = resolveExtensionSql();
      if (extSql != null) {
        executeSqlFile(stmt, extSql);
      }
    }

    AtomicLong idSeq = new AtomicLong(9000L);
    billRepository = new MybatisBillRepository(dataSource, CLOCK);
    billingPlanRepository = new MybatisBillingPlanRepository(dataSource, CLOCK);
    tariffPlanRepository = new MybatisUtilityTariffPlanRepository(dataSource, idSeq::incrementAndGet, CLOCK);
  }

  @Test
  void billRepositoryRoundTripOptimisticCasAndTenantIsolation() {
    Bill bill = new Bill(
        101L,
        TENANT_A,
        "BILL-2026-0001",
        501L,
        701L,
        Instant.parse("2026-06-01T00:00:00Z"),
        Instant.parse("2026-07-01T00:00:00Z"),
        LocalDate.of(2026, 6, 15));
    bill.addItem(new BillItem(
        1001L, TENANT_A, ChargeType.RENT, "Monthly rent",
        new BigDecimal("1"), new BigDecimal("5000.00"), new BigDecimal("200.00"),
        301L, "{\"rule\":\"rent\"}"));
    bill.addItem(new BillItem(
        1002L, TENANT_A, ChargeType.PROPERTY_MANAGEMENT_FEE, "Property fee",
        new BigDecimal("100"), new BigDecimal("3.50"), BigDecimal.ZERO,
        302L, "{\"rule\":\"property\"}"));

    billRepository.save(bill);

    // findById loads bill + items
    Bill loaded = billRepository.findById(TENANT_A, 101L).orElseThrow();
    assertEquals("BILL-2026-0001", loaded.billNo());
    assertEquals(BillStatus.DRAFT, loaded.status());
    assertEquals(0, loaded.version());
    assertEquals(2, loaded.items().size());
    assertEquals(new BigDecimal("5350.00"), loaded.originalAmount());
    assertEquals(new BigDecimal("200.00"), loaded.adjustmentAmount());
    assertEquals(new BigDecimal("5150.00"), loaded.payableAmount());

    // findByBillNo returns full bill + items
    Bill byNo = billRepository.findByBillNo(TENANT_A, "BILL-2026-0001").orElseThrow();
    assertEquals(101L, byNo.id());
    assertEquals(2, byNo.items().size());

    // tenant isolation on reads
    assertTrue(billRepository.findById(TENANT_B, 101L).isEmpty());
    assertTrue(billRepository.findByBillNo(TENANT_B, "BILL-2026-0001").isEmpty());
    assertTrue(billRepository.listByCustomer(TENANT_B, 701L, null).isEmpty());

    // listByCustomer with status filter
    assertEquals(1, billRepository.listByCustomer(TENANT_A, 701L, null).size());
    assertEquals(1, billRepository.listByCustomer(TENANT_A, 701L, "DRAFT").size());
    assertTrue(billRepository.listByCustomer(TENANT_A, 701L, "ISSUED").isEmpty());

    // optimistic CAS: wrong tenant fails, right tenant + version 0 succeeds, stale version 0 fails
    assertFalse(billRepository.issueWithOptimisticLock(TENANT_B, 101L, 0));
    assertTrue(billRepository.issueWithOptimisticLock(TENANT_A, 101L, 0));
    assertFalse(billRepository.issueWithOptimisticLock(TENANT_A, 101L, 0));

    // reloaded issued bill has status ISSUED, version 1, and items loaded
    Bill issued = billRepository.findById(TENANT_A, 101L).orElseThrow();
    assertEquals(BillStatus.ISSUED, issued.status());
    assertEquals(1, issued.version());
    assertEquals(2, issued.items().size());
    assertEquals(1, billRepository.listByCustomer(TENANT_A, 701L, "ISSUED").size());
    assertTrue(billRepository.listByCustomer(TENANT_A, 701L, "DRAFT").isEmpty());
  }

  @Test
  void billingPlanRepositoryRoundTripAndTenantIsolation() {
    BillingPlan draft = new BillingPlan(201L, TENANT_A, 501L, 1);
    billingPlanRepository.save(draft);

    BillingPlan active = new BillingPlan(202L, TENANT_A, 501L, 2);
    active.activate();
    billingPlanRepository.save(active);

    BillingPlan loadedDraft = billingPlanRepository.findByAgreementAndVersion(TENANT_A, 501L, 1).orElseThrow();
    assertEquals(201L, loadedDraft.id());
    assertEquals(BillingPlanStatus.DRAFT, loadedDraft.status());

    BillingPlan loadedActive = billingPlanRepository.findByAgreementAndVersion(TENANT_A, 501L, 2).orElseThrow();
    assertEquals(202L, loadedActive.id());
    assertEquals(BillingPlanStatus.ACTIVE, loadedActive.status());

    assertTrue(billingPlanRepository.findByAgreementAndVersion(TENANT_B, 501L, 1).isEmpty());
    assertTrue(billingPlanRepository.findByAgreementAndVersion(TENANT_A, 501L, 99).isEmpty());
  }

  @Test
  void utilityTariffPlanRepositoryRoundTripVersioningAndTenantIsolation() {
    assertEquals(1, tariffPlanRepository.nextVersionNo(TENANT_A, "ELEC-TIER"));

    UtilityTariffPlan v1 = new UtilityTariffPlan(
        301L,
        TENANT_A,
        "ELEC-TIER",
        TariffPricingMode.TIERED,
        "CNY",
        "kWh",
        1,
        Instant.parse("2026-01-01T00:00:00Z"),
        Instant.parse("2026-12-31T23:59:59Z"),
        List.of(
            new TariffTier("T1", new BigDecimal("100"), new BigDecimal("0.50")),
            new TariffTier("T2", new BigDecimal("300"), new BigDecimal("0.80")),
            new TariffTier("T3", null, new BigDecimal("1.20"))));
    tariffPlanRepository.save(v1, "ELECTRIC");

    assertEquals(2, tariffPlanRepository.nextVersionNo(TENANT_A, "ELEC-TIER"));
    assertEquals(1, tariffPlanRepository.nextVersionNo(TENANT_B, "ELEC-TIER"));

    UtilityTariffPlan loaded = tariffPlanRepository.findById(TENANT_A, 301L).orElseThrow();
    assertEquals(301L, loaded.id());
    assertEquals("ELEC-TIER", loaded.tariffCode());
    assertEquals(TariffPricingMode.TIERED, loaded.pricingMode());
    assertEquals("CNY", loaded.currency());
    assertEquals("kWh", loaded.unitCode());
    assertEquals(1, loaded.versionNo());
    assertEquals(3, loaded.tiers().size());
    assertEquals("T1", loaded.tiers().get(0).tierCode());
    assertEquals(0, new BigDecimal("100").compareTo(loaded.tiers().get(0).upperBound()));
    assertEquals("T3", loaded.tiers().get(2).tierCode());
    assertNull(loaded.tiers().get(2).upperBound());

    // 100*0.50 + 200*0.80 + 50*1.20 = 50 + 160 + 60 = 270.00
    assertEquals(new BigDecimal("270.00"), loaded.calculate(new BigDecimal("350")));

    // tenant isolation
    assertTrue(tariffPlanRepository.findById(TENANT_B, 301L).isEmpty());
  }

  private static Path resolveSpecBillingFlywayDir() {
    Path[] candidates = {
        Path.of("../../../spec/alop-v7.0/03-database/flyway/billing"),
        Path.of("spec/alop-v7.0/03-database/flyway/billing")
    };
    for (Path p : candidates) {
      if (Files.isDirectory(p)) {
        return p;
      }
    }
    throw new IllegalStateException("Cannot locate spec/alop-v7.0/03-database/flyway/billing");
  }

  private static Path resolveExtensionSql() {
    Path[] candidates = {
        Path.of("src/main/resources/db/extensions/V100__sales_billing_extension.sql"),
        Path.of("backend/alop-billing/alop-billing-server/src/main/resources/db/extensions/V100__sales_billing_extension.sql")
    };
    for (Path p : candidates) {
      if (Files.isRegularFile(p)) {
        return p;
      }
    }
    return null;
  }

  private static void executeSqlFile(Statement stmt, Path sqlFile) throws Exception {
    String sql = Files.readString(sqlFile, StandardCharsets.UTF_8);
    StringBuilder current = new StringBuilder();
    for (String line : sql.split("\\R")) {
      String trimmed = line.trim();
      if (trimmed.isEmpty() || trimmed.startsWith("--")) {
        continue;
      }
      current.append(line).append('\n');
      if (trimmed.endsWith(";")) {
        String statement = current.toString().trim();
        statement = statement.substring(0, statement.length() - 1);
        if (!statement.isBlank()) {
          executeH2Compatible(stmt, statement);
        }
        current.setLength(0);
      }
    }
    String tail = current.toString().trim();
    if (!tail.isBlank()) {
      executeH2Compatible(stmt, tail);
    }
  }

  private static void executeH2Compatible(Statement stmt, String statement) throws Exception {
    String cleaned = statement.replaceAll("(?i)\\s+AFTER\\s+[a-zA-Z0-9_`]+", "");
    if (cleaned.toUpperCase().startsWith("ALTER TABLE ") && cleaned.toUpperCase().contains("ADD COLUMN ")) {
      int firstAdd = cleaned.toUpperCase().indexOf("ADD COLUMN ");
      String prefix = cleaned.substring(0, firstAdd).trim();
      String rest = cleaned.substring(firstAdd);
      String[] parts = rest.split(",\\s*(?i)(?=ADD COLUMN\\s+)");
      if (parts.length > 1) {
        for (String part : parts) {
          stmt.execute(prefix + " " + part.trim());
        }
        return;
      }
    }
    stmt.execute(cleaned);
  }
}
