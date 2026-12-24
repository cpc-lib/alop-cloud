package com.company.alop.ownersettlement.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.ownersettlement.api.enums.AgreementStatus;
import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.api.enums.OwnerStatus;
import com.company.alop.ownersettlement.api.enums.OwnerType;
import com.company.alop.ownersettlement.api.enums.SettlementBatchType;
import com.company.alop.ownersettlement.api.enums.SettlementLineCategory;
import com.company.alop.ownersettlement.api.enums.SettlementRuleStatus;
import com.company.alop.ownersettlement.api.enums.SettlementRuleType;
import com.company.alop.ownersettlement.api.enums.SettlementSourceType;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import com.company.alop.ownersettlement.domain.owner.PropertyOwner;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementBatch;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import com.company.alop.ownersettlement.domain.settlementrule.RuleTier;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRuleSpec;
import com.company.alop.ownersettlement.domain.statement.OwnerStatement;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Real H2 ({@code MODE=MySQL;DATABASE_TO_LOWER=TRUE}) persistence tests executing the frozen
 * Flyway schema {@code spec/alop-v7.0/03-database/flyway/owner-settlement/V1__init.sql}.
 */
class MyBatisOwnerSettlementRepositoriesTest {

  private static final long TENANT_A = 1001L;
  private static final long TENANT_B = 2002L;
  private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
  private static final Instant T1 = Instant.parse("2026-12-02T00:00:00Z");
  private static final Instant T2 = Instant.parse("2026-12-03T00:00:00Z");

  private DataSource dataSource;
  private MyBatisPropertyOwnerRepository ownerRepo;
  private MyBatisOwnerOperatingAgreementRepository agreementRepo;
  private MyBatisSettlementRuleRepository ruleRepo;
  private MyBatisOwnerSettlementBatchRepository batchRepo;
  private MyBatisOwnerStatementRepository statementRepo;

  @BeforeEach
  void setUp() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL(
        "jdbc:h2:mem:os_domain_" + UUID.randomUUID().toString().replace("-", "")
            + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    this.dataSource = ds;
    executeFlywayInit(ds);
    this.ownerRepo = new MyBatisPropertyOwnerRepository(ds);
    this.agreementRepo = new MyBatisOwnerOperatingAgreementRepository(ds);
    this.ruleRepo = new MyBatisSettlementRuleRepository(ds);
    this.batchRepo = new MyBatisOwnerSettlementBatchRepository(ds);
    this.statementRepo = new MyBatisOwnerStatementRepository(ds);
  }

  @Test
  void propertyOwnerCrudCasAndTenantIsolation() {
    PropertyOwner owner = PropertyOwner.create(1L, TENANT_A, "OWN-001", OwnerType.COMPANY, "Acme Holdings", "TAX-1", T0);
    ownerRepo.save(owner);

    PropertyOwner loaded = ownerRepo.findById(TENANT_A, 1L).orElseThrow();
    assertEquals("OWN-001", loaded.ownerNo());
    assertEquals(OwnerStatus.ACTIVE, loaded.status());
    assertEquals(0, loaded.version());

    assertTrue(ownerRepo.findByOwnerNo(TENANT_A, "OWN-001").isPresent());
    assertTrue(ownerRepo.findById(TENANT_B, 1L).isEmpty());
    assertTrue(ownerRepo.findByOwnerNo(TENANT_B, "OWN-001").isEmpty());
    assertEquals(1, ownerRepo.findByTenant(TENANT_A).size());
    assertEquals(0, ownerRepo.findByTenant(TENANT_B).size());

    PropertyOwner copyA = ownerRepo.findById(TENANT_A, 1L).orElseThrow();
    PropertyOwner copyB = ownerRepo.findById(TENANT_A, 1L).orElseThrow();

    copyA.updateProfile("Acme Holdings Ltd", "TAX-2", T1);
    ownerRepo.save(copyA);
    assertEquals(1, ownerRepo.findById(TENANT_A, 1L).orElseThrow().version());
    assertEquals("Acme Holdings Ltd", ownerRepo.findById(TENANT_A, 1L).orElseThrow().ownerName());

    copyB.changeStatus(OwnerStatus.SUSPENDED, T2);
    OwnerSettlementDomainException ex = assertThrows(
        OwnerSettlementDomainException.class, () -> ownerRepo.save(copyB));
    assertEquals(OwnerSettlementErrors.OS_OPTIMISTIC_LOCK_CONFLICT, ex.errorCode());
  }

  @Test
  void operatingAgreementCrudCasAndTenantIsolation() {
    OwnerOperatingAgreement agr = OwnerOperatingAgreement.create(
        10L, TENANT_A, 1L, 501L, "AGR-2026-01",
        LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1), T0);
    agreementRepo.save(agr);

    OwnerOperatingAgreement loaded = agreementRepo.findById(TENANT_A, 10L).orElseThrow();
    assertEquals("AGR-2026-01", loaded.agreementNo());
    assertEquals(LocalDate.of(2026, 1, 1), loaded.effectiveFrom());
    assertEquals(LocalDate.of(2027, 1, 1), loaded.effectiveTo());
    assertEquals(1, agreementRepo.findByOwner(TENANT_A, 1L).size());
    assertEquals(1, agreementRepo.findByOwnerAndAsset(TENANT_A, 1L, 501L).size());
    assertTrue(agreementRepo.findById(TENANT_B, 10L).isEmpty());
    assertEquals(0, agreementRepo.findByOwner(TENANT_B, 1L).size());

    OwnerOperatingAgreement copyA = agreementRepo.findById(TENANT_A, 10L).orElseThrow();
    OwnerOperatingAgreement copyB = agreementRepo.findById(TENANT_A, 10L).orElseThrow();

    copyA.terminate(T1);
    agreementRepo.save(copyA);
    assertEquals(AgreementStatus.TERMINATED, agreementRepo.findById(TENANT_A, 10L).orElseThrow().status());

    copyB.terminate(T2);
    OwnerSettlementDomainException ex = assertThrows(
        OwnerSettlementDomainException.class, () -> agreementRepo.save(copyB));
    assertEquals(OwnerSettlementErrors.OS_OPTIMISTIC_LOCK_CONFLICT, ex.errorCode());
  }

  @Test
  void settlementRuleCrudJsonSpecsAndTenantIsolation() {
    SettlementRule fixedRule = new SettlementRule(
        20L, TENANT_A, 10L, SettlementRuleType.FIXED_PERCENTAGE,
        "{\"commissionRate\":\"0.12\"}",
        SettlementRuleSpec.fixedPercentage(new BigDecimal("0.12")),
        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 30), 1, SettlementRuleStatus.ACTIVE);
    ruleRepo.save(fixedRule);

    SettlementRule tieredRule = new SettlementRule(
        21L, TENANT_A, 10L, SettlementRuleType.TIERED_PERCENTAGE,
        "{\"tiers\":2}",
        SettlementRuleSpec.tieredPercentage(List.of(
            new RuleTier(new BigDecimal("10000"), new BigDecimal("0.10")),
            new RuleTier(null, new BigDecimal("0.15")))),
        LocalDate.of(2026, 7, 1), null, 2, SettlementRuleStatus.ACTIVE);
    ruleRepo.save(tieredRule);

    SettlementRule loadedFixed = ruleRepo.findById(TENANT_A, 20L).orElseThrow();
    assertEquals(0, new BigDecimal("0.12").compareTo(loadedFixed.spec().commissionRate()));
    assertEquals(SettlementRuleStatus.ACTIVE, loadedFixed.status());

    SettlementRule loadedTiered = ruleRepo.findById(TENANT_A, 21L).orElseThrow();
    assertEquals(2, loadedTiered.spec().tiers().size());
    assertNull(loadedTiered.spec().tiers().get(1).upToAmount());
    assertEquals(0, new BigDecimal("0.15").compareTo(loadedTiered.spec().tiers().get(1).commissionRate()));

    assertEquals(2, ruleRepo.findByAgreement(TENANT_A, 10L).size());
    assertEquals(2, ruleRepo.findByTenant(TENANT_A).size());
    assertTrue(ruleRepo.findById(TENANT_B, 20L).isEmpty());
    assertEquals(0, ruleRepo.findByTenant(TENANT_B).size());

    loadedFixed.supersede();
    ruleRepo.save(loadedFixed);
    assertEquals(SettlementRuleStatus.SUPERSEDED, ruleRepo.findById(TENANT_A, 20L).orElseThrow().status());
  }

  @Test
  void settlementBatchCrudClosedBatchProtectionCasAndTenantIsolation() {
    OwnerSettlementBatch batch = OwnerSettlementBatch.createDraft(
        100L, TENANT_A, "OSB-202612-01", 1L,
        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), "CNY", T0);
    batchRepo.save(batch);

    // Tenant isolation
    assertTrue(batchRepo.findById(TENANT_B, 100L).isEmpty());
    assertTrue(batchRepo.findByBatchNo(TENANT_B, "OSB-202612-01").isEmpty());
    assertEquals(1, batchRepo.findByTenant(TENANT_A, 1L, OwnerSettlementStatus.DRAFT).size());
    assertEquals(0, batchRepo.findByTenant(TENANT_B, 1L, OwnerSettlementStatus.DRAFT).size());

    // Optimistic CAS conflict on DRAFT -> CALCULATED
    OwnerSettlementBatch copyA = batchRepo.findById(TENANT_A, 100L).orElseThrow();
    OwnerSettlementBatch copyB = batchRepo.findById(TENANT_A, 100L).orElseThrow();

    OwnerSettlementItem item = new OwnerSettlementItem(
        1001L, TENANT_A, 100L,
        SourceReference.of(SettlementSourceType.RECEIVABLE_ALLOCATION, "55001"),
        SettlementLineCategory.REVENUE,
        MoneyAmount.of("10000.00"),
        MoneyAmount.of("1200.00"),
        MoneyAmount.of("8800.00"),
        "{\"ruleVersion\":1}");
    copyA.applyCalculatedItems(List.of(item), T1);
    batchRepo.save(copyA);

    OwnerSettlementBatch calculated = batchRepo.findById(TENANT_A, 100L).orElseThrow();
    assertEquals(OwnerSettlementStatus.CALCULATED, calculated.status());
    assertEquals(1, calculated.version());
    assertEquals(MoneyAmount.of("8800.00"), calculated.payableAmount());
    assertEquals(1, calculated.items().size());
    assertEquals("55001", calculated.items().get(0).source().sourceId());
    assertEquals(SettlementLineCategory.REVENUE, calculated.items().get(0).category());
    assertEquals("{\"ruleVersion\":1}", calculated.items().get(0).calculationTraceJson());

    // Closed / immutable batch protection (INV-OS-4)
    copyB.transitionTo(OwnerSettlementStatus.CALCULATED, T2);
    OwnerSettlementDomainException immEx = assertThrows(
        OwnerSettlementDomainException.class, () -> batchRepo.save(copyB));
    assertEquals(OwnerSettlementErrors.OS_BATCH_IMMUTABLE, immEx.errorCode());

    // Re-saving calculated batch in REVIEWING must also be blocked by immutable guard
    calculated.transitionTo(OwnerSettlementStatus.REVIEWING, T2);
    OwnerSettlementDomainException immEx2 = assertThrows(
        OwnerSettlementDomainException.class, () -> batchRepo.save(calculated));
    assertEquals(OwnerSettlementErrors.OS_BATCH_IMMUTABLE, immEx2.errorCode());

    // Adjustment batch with empty draft and non-numeric reversal item round-trip
    OwnerSettlementBatch adj = OwnerSettlementBatch.createAdjustmentDraft(
        101L, TENANT_A, "OSB-ADJ-01", 1L, 100L,
        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), "CNY", T1);
    batchRepo.save(adj);
    OwnerSettlementBatch loadedAdj = batchRepo.findById(TENANT_A, 101L).orElseThrow();
    assertEquals(SettlementBatchType.ADJUSTMENT, loadedAdj.batchType());
    assertEquals(100L, loadedAdj.originalBatchId());
    assertTrue(loadedAdj.items().isEmpty());

    OwnerSettlementItem reversal = item.reversal(1002L, 101L, "correction");
    loadedAdj.applyCalculatedItems(List.of(reversal), T2);
    batchRepo.save(loadedAdj);

    OwnerSettlementBatch loadedCalcAdj = batchRepo.findById(TENANT_A, 101L).orElseThrow();
    assertEquals(SettlementBatchType.ADJUSTMENT, loadedCalcAdj.batchType());
    assertEquals(100L, loadedCalcAdj.originalBatchId());
    assertEquals(1, loadedCalcAdj.items().size());
    assertEquals(SettlementSourceType.REVERSAL, loadedCalcAdj.items().get(0).source().sourceType());
    assertEquals(reversal.source().sourceId(), loadedCalcAdj.items().get(0).source().sourceId());
  }

  @Test
  void statementCrudCasPayableLinkAndIsolationFromBatches() {
    OwnerSettlementBatch batch = OwnerSettlementBatch.createDraft(
        200L, TENANT_A, "OSB-STMT-SRC", 1L,
        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), "CNY", T0);
    batchRepo.save(batch);

    OwnerStatement stmt = new OwnerStatement(
        300L, TENANT_A, "STMT-202612-01", 1L,
        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31),
        MoneyAmount.of("10000.00"), MoneyAmount.of("1000.00"), MoneyAmount.of("9000.00"),
        "CNY", List.of(200L), OwnerSettlementStatus.REVIEWING, null, null, 0, T0, T0);
    statementRepo.save(stmt);

    // Statement and batch views do not bleed into each other
    assertTrue(batchRepo.findById(TENANT_A, 300L).isEmpty());
    assertEquals(1, batchRepo.findByTenant(TENANT_A, 1L, null).size());
    assertTrue(statementRepo.findById(TENANT_A, 200L).isEmpty());
    assertEquals(1, statementRepo.findByOwner(TENANT_A, 1L).size());

    // Tenant isolation
    assertTrue(statementRepo.findById(TENANT_B, 300L).isEmpty());
    assertEquals(0, statementRepo.findByOwner(TENANT_B, 1L).size());

    // Optimistic CAS approve + conflict
    OwnerStatement copyA = statementRepo.findById(TENANT_A, 300L).orElseThrow();
    OwnerStatement copyB = statementRepo.findById(TENANT_A, 300L).orElseThrow();

    copyA.approve(0, "Approved by finance lead", T1);
    statementRepo.save(copyA);

    copyB.reject(0, "Reject stale", T2);
    OwnerSettlementDomainException ex = assertThrows(
        OwnerSettlementDomainException.class, () -> statementRepo.save(copyB));
    assertEquals(OwnerSettlementErrors.OS_OPTIMISTIC_LOCK_CONFLICT, ex.errorCode());

    OwnerStatement approved = statementRepo.findById(TENANT_A, 300L).orElseThrow();
    assertEquals(OwnerSettlementStatus.APPROVED, approved.status());
    assertEquals(1, approved.version());
    assertEquals("Approved by finance lead", approved.decisionReason());
    assertEquals(List.of(200L), approved.batchIds());
    assertNotNull(approved.payableLink());
    assertEquals(OwnerPayableStatus.PENDING, approved.payableLink().status());

    // Confirm AP payable link round-trip
    approved.confirmApPayable(9001L, OwnerPayableStatus.CREATED, T2);
    statementRepo.save(approved);

    OwnerStatement payableCreated = statementRepo.findById(TENANT_A, 300L).orElseThrow();
    assertEquals(OwnerSettlementStatus.PAYABLE_CREATED, payableCreated.status());
    assertEquals(9001L, payableCreated.payableLink().apPayableId());
    assertEquals(OwnerPayableStatus.CREATED, payableCreated.payableLink().status());
  }

  private static void executeFlywayInit(DataSource ds) throws Exception {
    Path sqlPath = locateFlywaySql();
    String ddl = Files.readString(sqlPath, StandardCharsets.UTF_8);
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      for (String statement : ddl.split(";")) {
        String trimmed = statement.trim();
        if (!trimmed.isEmpty()) {
          st.execute(trimmed);
        }
      }
    }
  }

  private static Path locateFlywaySql() throws IOException {
    Path relative = Path.of("spec/alop-v7.0/03-database/flyway/owner-settlement/V1__init.sql");
    Path current = Path.of("").toAbsolutePath().normalize();
    for (int i = 0; i < 6 && current != null; i++) {
      Path candidate = current.resolve(relative);
      if (Files.isRegularFile(candidate)) {
        return candidate;
      }
      current = current.getParent();
    }
    throw new IOException("Could not locate " + relative + " from " + Path.of("").toAbsolutePath());
  }
}
