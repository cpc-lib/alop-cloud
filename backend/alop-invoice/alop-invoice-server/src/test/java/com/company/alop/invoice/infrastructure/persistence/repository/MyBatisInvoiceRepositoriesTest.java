package com.company.alop.invoice.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.invoice.api.enums.InvoiceStatus;
import com.company.alop.invoice.domain.application.DeliveryMode;
import com.company.alop.invoice.domain.application.InvoiceApplicationRecord;
import com.company.alop.invoice.domain.delivery.DeliveryInstruction;
import com.company.alop.invoice.domain.delivery.DeliveryInstructionStatus;
import com.company.alop.invoice.domain.invoice.Invoice;
import com.company.alop.invoice.domain.redflush.RedFlushApplication;
import com.company.alop.invoice.domain.redflush.RedFlushStatus;
import com.company.alop.invoice.domain.relation.InvoiceRelation;
import com.company.alop.invoice.domain.relation.InvoiceRelationType;
import com.company.alop.invoice.infrastructure.persistence.mapper.InvoiceDomainMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * H2 MySQL-mode verification tests for all 5 {@link MyBatisInvoiceRepositories}
 * against Flyway {@code V1__init.sql} and {@code V2__invoice_email_delivery.sql}.
 */
class MyBatisInvoiceRepositoriesTest {

  private static final long TENANT_A = 1001L;
  private static final long TENANT_B = 2002L;
  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private SqlSessionFactory sqlSessionFactory;

  @BeforeEach
  void setUp() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL(
        "jdbc:h2:mem:invoice_repo_"
            + UUID.randomUUID().toString().replace("-", "")
            + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");

    Path repoRoot = locateRepoRoot();
    executeSqlScript(ds, repoRoot.resolve("spec/alop-v7.0/03-database/flyway/invoice/V1__init.sql"));
    executeSqlScript(
        ds,
        repoRoot.resolve(
            "spec/alop-v7.0/03-database/flyway/invoice/V2__invoice_email_delivery.sql"));

    sqlSessionFactory =
        MybatisSqlSessionFactoryHelper.build(
            ds, List.of(InvoiceDomainMapper.class), List.of("mapper/InvoiceDomainMapper.xml"));
  }

  @Test
  void invoicesRepositorySupportsCrudOptimisticCasAndTenantIsolation() {
    MyBatisInvoiceRepositories.Invoices repo =
        new MyBatisInvoiceRepositories.Invoices(sqlSessionFactory, CLOCK);

    Invoice inv = Invoice.draft(101L, TENANT_A, "INV-APP-101", new BigDecimal("520.00"));
    assertTrue(repo.save(inv, 0));

    // Tenant isolation
    assertTrue(repo.findById(TENANT_A, 101L).isPresent());
    assertTrue(repo.findById(TENANT_B, 101L).isEmpty());

    // Advance DRAFT -> SUBMITTED -> APPROVED -> ISSUING -> ISSUED
    inv.submit();
    inv.approve();
    inv.requestIssue();
    inv.providerSuccess("PROV-INV-101");
    assertTrue(repo.save(inv, 0));

    // Stale CAS fails
    assertFalse(repo.save(inv, 0));

    // Wrong tenant cannot mutate tenant A invoice
    Invoice spoofed = Invoice.draft(101L, TENANT_B, "INV-APP-101", new BigDecimal("520.00"));
    assertFalse(repo.save(spoofed, 1));

    Invoice reloaded = repo.findById(TENANT_A, 101L).orElseThrow();
    assertEquals(InvoiceStatus.ISSUED, reloaded.status());
    assertEquals("PROV-INV-101", reloaded.providerInvoiceNo());
    assertEquals(new BigDecimal("520.00"), reloaded.amount());

    // Interface save() path updates via CAS (1 -> 2)
    reloaded.requestRedFlush();
    repo.save(reloaded);
    assertEquals(InvoiceStatus.RED_FLUSHING, repo.findById(TENANT_A, 101L).orElseThrow().status());
  }

  @Test
  void applicationsRepositorySupportsCrudUnknownQueryOptimisticCasAndTenantIsolation() {
    MyBatisInvoiceRepositories.Applications repo =
        new MyBatisInvoiceRepositories.Applications(sqlSessionFactory);

    InvoiceApplicationRecord app =
        InvoiceApplicationRecord.draft(
            201L,
            TENANT_A,
            "APP-201",
            88L,
            "VAT_NORMAL",
            "ACME Corp",
            new BigDecimal("1000.00"),
            DeliveryMode.EMAIL_AUTO_AFTER_ISSUE,
            List.of());
    repo.save(app);

    // Tenant isolation
    assertTrue(repo.findById(TENANT_A, 201L).isPresent());
    assertTrue(repo.findById(TENANT_B, 201L).isEmpty());
    assertTrue(repo.findByApplicationNo(TENANT_A, "APP-201").isPresent());
    assertTrue(repo.findByApplicationNo(TENANT_B, "APP-201").isEmpty());

    // Same applicationNo allowed in different tenant
    InvoiceApplicationRecord otherTenant =
        InvoiceApplicationRecord.draft(
            202L,
            TENANT_B,
            "APP-201",
            99L,
            "VAT_NORMAL",
            "Beta Corp",
            new BigDecimal("300.00"),
            DeliveryMode.NONE,
            List.of());
    repo.save(otherTenant);
    assertEquals(202L, repo.findByApplicationNo(TENANT_B, "APP-201").orElseThrow().id());

    // Submit -> version 0 -> 1
    InvoiceApplicationRecord loaded = repo.findById(TENANT_A, 201L).orElseThrow();
    loaded.submit(NOW);
    repo.save(loaded);
    assertEquals(1, repo.findById(TENANT_A, 201L).orElseThrow().version());

    // Stale copy (same version 1) rejected with BusinessException
    assertThrows(BusinessException.class, () -> repo.save(loaded));

    // Approve -> requestIssue -> markUnknown
    InvoiceApplicationRecord submitted = repo.findById(TENANT_A, 201L).orElseThrow();
    submitted.approve();
    assertTrue(repo.save(submitted, 1));
    assertFalse(repo.save(submitted, 1)); // stale CAS

    InvoiceApplicationRecord approved = repo.findById(TENANT_A, 201L).orElseThrow();
    approved.requestIssue("REQ-201");
    approved.markUnknown();
    assertTrue(repo.save(approved, 2));

    List<InvoiceApplicationRecord> unknown = repo.listUnknown(10);
    assertEquals(1, unknown.size());
    assertEquals(201L, unknown.get(0).id());
    assertEquals(InvoiceStatus.UNKNOWN, unknown.get(0).status());
    assertEquals("REQ-201", unknown.get(0).providerRequestNo());
    assertEquals(DeliveryMode.EMAIL_AUTO_AFTER_ISSUE, unknown.get(0).deliveryMode());
  }

  @Test
  void redFlushesRepositorySupportsCrudUnknownQueryStatusCasAndTenantIsolation() {
    MyBatisInvoiceRepositories.RedFlushes repo =
        new MyBatisInvoiceRepositories.RedFlushes(sqlSessionFactory);

    RedFlushApplication rf =
        RedFlushApplication.draft(301L, TENANT_A, 101L, "Customer requested correction", NOW);
    repo.save(rf);

    // Tenant isolation
    assertTrue(repo.findById(TENANT_A, 301L).isPresent());
    assertTrue(repo.findById(TENANT_B, 301L).isEmpty());

    // Advance DRAFT -> SUBMITTED -> APPROVED -> PROCESSING -> UNKNOWN
    rf.submit();
    rf.approve();
    rf.startProcessing("RF-REQ-301");
    rf.markUnknown();
    assertTrue(repo.saveStatusCas(rf, RedFlushStatus.DRAFT));
    assertFalse(repo.saveStatusCas(rf, RedFlushStatus.DRAFT)); // stale CAS

    // Wrong tenant cannot mutate
    RedFlushApplication spoofed =
        RedFlushApplication.draft(301L, TENANT_B, 101L, "Spoofed", NOW);
    assertFalse(repo.saveStatusCas(spoofed, RedFlushStatus.UNKNOWN));

    List<RedFlushApplication> unknown = repo.listUnknown(10);
    assertEquals(1, unknown.size());
    assertEquals(301L, unknown.get(0).id());
    assertEquals("RF-REQ-301", unknown.get(0).providerRequestNo());

    // Resolve UNKNOWN -> FAILED
    RedFlushApplication reloaded = repo.findById(TENANT_A, 301L).orElseThrow();
    reloaded.resolveUnknownFailed();
    repo.save(reloaded);
    assertEquals(RedFlushStatus.FAILED, repo.findById(TENANT_A, 301L).orElseThrow().status());
    assertTrue(repo.listUnknown(10).isEmpty());
  }

  @Test
  void relationsRepositorySupportsSaveQueryAndTenantIsolation() {
    MyBatisInvoiceRepositories.Relations repo =
        new MyBatisInvoiceRepositories.Relations(sqlSessionFactory, CLOCK);

    InvoiceRelation rel =
        new InvoiceRelation(401L, TENANT_A, 101L, 102L, InvoiceRelationType.RED_FLUSH, NOW);
    repo.save(rel);

    List<InvoiceRelation> tenantARelations = repo.findBySourceInvoiceId(TENANT_A, 101L);
    assertEquals(1, tenantARelations.size());
    assertEquals(102L, tenantARelations.get(0).targetInvoiceId());
    assertEquals(InvoiceRelationType.RED_FLUSH, tenantARelations.get(0).relationType());

    // Tenant isolation
    assertTrue(repo.findBySourceInvoiceId(TENANT_B, 101L).isEmpty());
  }

  @Test
  void deliveriesRepositorySupportsCrudCasTenantIsolationAndNeverMutatesIssuedInvoice() {
    MyBatisInvoiceRepositories.Invoices invoiceRepo =
        new MyBatisInvoiceRepositories.Invoices(sqlSessionFactory, CLOCK);
    MyBatisInvoiceRepositories.Deliveries deliveryRepo =
        new MyBatisInvoiceRepositories.Deliveries(sqlSessionFactory, CLOCK);

    Invoice invoice = Invoice.draft(501L, TENANT_A, "INV-APP-501", new BigDecimal("888.00"));
    invoice.submit();
    invoice.approve();
    invoice.requestIssue();
    invoice.providerSuccess("PROV-INV-501");
    invoiceRepo.save(invoice);

    DeliveryInstruction d = DeliveryInstruction.created(601L, TENANT_A, 501L, NOW);
    assertTrue(deliveryRepo.save(d, 0));

    // Tenant isolation
    assertTrue(deliveryRepo.findById(TENANT_A, 601L).isPresent());
    assertTrue(deliveryRepo.findById(TENANT_B, 601L).isEmpty());
    assertEquals(1, deliveryRepo.findByInvoiceId(TENANT_A, 501L).size());
    assertTrue(deliveryRepo.findByInvoiceId(TENANT_B, 501L).isEmpty());

    // Advance CREATED -> QUEUED -> SENDING -> FAILED
    d.queue();
    d.startSending();
    d.fail();
    assertTrue(deliveryRepo.save(d, 0));
    assertFalse(deliveryRepo.save(d, 0)); // stale CAS

    DeliveryInstruction reloaded = deliveryRepo.findById(TENANT_A, 601L).orElseThrow();
    assertEquals(DeliveryInstructionStatus.FAILED, reloaded.status());

    // Email delivery failure NEVER mutates Invoice ISSUED status
    assertEquals(
        InvoiceStatus.ISSUED, invoiceRepo.findById(TENANT_A, 501L).orElseThrow().status());
  }

  private static Path locateRepoRoot() {
    Path current = Path.of("").toAbsolutePath().normalize();
    while (current != null) {
      if (Files.isRegularFile(
          current.resolve("spec/alop-v7.0/03-database/flyway/invoice/V1__init.sql"))) {
        return current;
      }
      current = current.getParent();
    }
    throw new IllegalStateException("Could not locate repository root containing spec/alop-v7.0/");
  }

  private static void executeSqlScript(JdbcDataSource ds, Path scriptPath) throws Exception {
    String sql = Files.readString(scriptPath, StandardCharsets.UTF_8).lines()
        .filter(line -> !line.stripLeading().startsWith("--"))
        .reduce("", (a, b) -> a + "\n" + b);
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      for (String rawStatement : sql.split(";")) {
        String cleaned = rawStatement.strip().replaceAll("(?i)\\s+AFTER\\s+[a-zA-Z0-9_`]+", "");
        if (cleaned.isEmpty()) {
          continue;
        }
        String upper = cleaned.toUpperCase();
        if (upper.startsWith("ALTER TABLE ") && upper.contains("ADD COLUMN ")) {
          int firstAdd = upper.indexOf("ADD COLUMN ");
          String prefix = cleaned.substring(0, firstAdd).trim();
          String rest = cleaned.substring(firstAdd);
          String[] parts = rest.split(",\\s*(?i)(?=ADD COLUMN\\s+)");
          if (parts.length > 1) {
            for (String part : parts) {
              st.execute(prefix + " " + part.trim());
            }
            continue;
          }
        }
        st.execute(cleaned);
      }
    }
  }
}
