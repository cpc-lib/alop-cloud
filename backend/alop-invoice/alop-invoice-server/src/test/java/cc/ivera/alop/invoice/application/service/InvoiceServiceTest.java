package cc.ivera.alop.invoice.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.datascope.DataScopeContext;
import cc.ivera.alop.framework.datascope.DataScopeContextHolder;
import cc.ivera.alop.framework.datascope.DataScopeType;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class InvoiceServiceTest {

  @Test
  void issuesBlueInvoiceAndRedFlushesWithOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:inv_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE invoice_application (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, application_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, invoice_type VARCHAR(32) NOT NULL, title VARCHAR(256) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, submitted_by BIGINT NULL, submitted_at TIMESTAMP NULL, provider_request_no VARCHAR(128) NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE invoice_application_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, application_id BIGINT NOT NULL, allocation_id BIGINT NOT NULL, requested_amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE invoice_red_flush_application (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, application_no VARCHAR(64) NOT NULL, original_invoice_id BIGINT NOT NULL, reason VARCHAR(512) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, workflow_instance_id VARCHAR(128) NULL, provider_request_no VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE invoice (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_no VARCHAR(128) NOT NULL, application_id BIGINT NOT NULL, provider VARCHAR(32) NOT NULL, provider_invoice_id VARCHAR(128) NULL, invoice_type VARCHAR(32) NOT NULL, blue_or_red VARCHAR(8) NOT NULL, amount DECIMAL(18,2) NOT NULL, tax_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, issued_at TIMESTAMP NULL, pdf_file_id BIGINT NULL, ofd_file_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, created_by BIGINT NULL, updated_by BIGINT NULL)");
      st.execute("CREATE TABLE invoice_provider_file (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_id BIGINT NOT NULL, provider VARCHAR(32) NOT NULL, provider_serial_no VARCHAR(128) NULL, pdf_url VARCHAR(1024) NULL, ofd_url VARCHAR(1024) NULL, xml_url VARCHAR(1024) NULL, img_urls VARCHAR(2048) NULL, url_source VARCHAR(32) NOT NULL DEFAULT 'QUERY_API', synced_at TIMESTAMP NOT NULL, expires_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE invoice_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_id BIGINT NOT NULL, item_name VARCHAR(256) NOT NULL, tax_rate DECIMAL(20,8) NULL, amount DECIMAL(18,2) NOT NULL, tax_amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE invoice_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, source_invoice_id BIGINT NOT NULL, target_invoice_id BIGINT NOT NULL, relation_type VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE invoice_delivery_instruction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_id BIGINT NOT NULL, application_id BIGINT NOT NULL, delivery_type VARCHAR(32) NOT NULL, source VARCHAR(32) NOT NULL, parent_instruction_id BIGINT NULL, template_code VARCHAR(64) NOT NULL, subject_snapshot VARCHAR(512) NULL, recipient_set_hash VARCHAR(128) NOT NULL, dedup_key VARCHAR(256) NULL, status VARCHAR(32) NOT NULL, notification_message_id BIGINT NULL, requested_by BIGINT NULL, requested_at TIMESTAMP NOT NULL, sent_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE invoice_delivery_recipient (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, instruction_id BIGINT NOT NULL, recipient_type VARCHAR(16) NOT NULL, email_ciphertext VARCHAR(1024) NOT NULL, email_hash VARCHAR(128) NOT NULL, display_name VARCHAR(256) NULL, created_at TIMESTAMP NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(100L);
    InvoiceService service = new InvoiceService(
        ds, ids::incrementAndGet, Clock.systemUTC(), new JdbcAuditLogWriter(ids::incrementAndGet));
    long appId = service.createApplication(10L, "INVAPP-1", 300L, "VAT_SPECIAL", "Acme Corp", new BigDecimal("9500.00"));
    assertEquals("SUBMITTED", service.submitApplication(10L, appId, 1L, 0).status());
    assertEquals(1, service.listApplications(10L, "SUBMITTED", 20).size());
    long invId = service.issueBlueInvoice(10L, appId, 0, "INV-001", "BAIWANG", "VAT_SPECIAL", new BigDecimal("9500.00"), new BigDecimal("570.00"));
    assertEquals(1, service.listInvoices(10L, "ISSUED", 20).size());

    // Admin one-click blue invoice issuance from C-portal application with items
    long app2 = service.createApplicationWithItems(
        10L, "INVAPP-2", 300L, "VAT_NORMAL", "星辰科技", new BigDecimal("1060.00"), 300L,
        List.of(new InvoiceService.ApplicationItemCmd(984101L, new BigDecimal("1060.00"))));
    InvoiceService.IssuedBlueInvoiceResult issued2 = service.issueBlueInvoiceFromApplication(
        10L, app2, 0, "INV-AUTO-002", "MOCK_NUONUO", null, 1001L);
    assertEquals("INV-AUTO-002", issued2.invoiceNo());
    assertEquals(new BigDecimal("60.00"), issued2.taxAmount());
    assertEquals("ISSUED", issued2.status());
    assertThrows(BusinessException.class, () -> service.issueBlueInvoiceFromApplication(
        10L, app2, 0, "INV-DUP", "MOCK_NUONUO", null, 1001L));
    InvoiceService.DeliveryInstructionView deliv = service.createEmailDelivery(
        10L, invId, List.of(new InvoiceService.EmailRecipientCmd("TO", "billing@acme.test", "Acme AP")),
        "INV_DEFAULT", null, 1L);
    assertEquals(1, service.listEmailDeliveries(10L, invId).size());
    assertEquals(1, service.getDeliveryInstruction(10L, deliv.instructionId()).recipients().size());
    assertThrows(IllegalArgumentException.class, () -> service.getDeliveryInstruction(0L, deliv.instructionId()));
    assertEquals("ISSUED", service.findInvoiceStatus(10L, invId));
    // DataScope row-level isolation on invoice.created_by (TEAM fails closed without team column)
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE invoice SET created_by = 1 WHERE id = " + invId);
    }
    try {
      DataScopeContextHolder.set(new DataScopeContext(10L, 2L, 1L, null, DataScopeType.SELF, "INVOICE", Set.of()));
      assertEquals("ISSUED", service.findInvoiceStatus(10L, invId));
      DataScopeContextHolder.set(new DataScopeContext(10L, 3L, 2L, null, DataScopeType.SELF, "INVOICE", Set.of()));
      assertEquals(null, service.findInvoiceStatus(10L, invId));
      DataScopeContextHolder.set(new DataScopeContext(10L, 3L, 2L, null, DataScopeType.TEAM, "INVOICE", Set.of()));
      assertEquals(null, service.findInvoiceStatus(10L, invId));
      DataScopeContextHolder.set(new DataScopeContext(10L, 3L, 2L, null, DataScopeType.ALL, "INVOICE", Set.of()));
      assertEquals("ISSUED", service.findInvoiceStatus(10L, invId));
    } finally {
      DataScopeContextHolder.clear();
    }
    assertThrows(BusinessException.class, () -> service.redFlushInvoice(10L, invId, 99, "INV-RED-001"));
    service.redFlushInvoice(10L, invId, 0, "INV-RED-001");
    assertEquals("RED_FLUSHED", service.findInvoiceStatus(10L, invId));

    // Reconcile UNKNOWN invoice issue and red-flush applications (default unknownOnly leaves rows intact)
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO invoice_application (id, tenant_id, application_no, customer_id, invoice_type, title, requested_amount, status, provider_request_no, version) "
          + "VALUES (700, 10, 'INVAPP-UNK', 300, 'VAT_NORMAL', 'Acme', 1200.00, 'UNKNOWN', 'PRQ-INV-1', 0)");
      st.execute("INSERT INTO invoice_red_flush_application (id, tenant_id, application_no, original_invoice_id, reason, requested_amount, status, provider_request_no, created_at) "
          + "VALUES (701, 10, 'REDAPP-UNK', 702, 'wrong tax title', 1200.00, 'UNKNOWN', 'PRQ-RED-1', CURRENT_TIMESTAMP)");
    }
    assertEquals(0, service.reconcileUnknownInvoices(InvoiceProviderQueryPort.unknownOnly(), 10));
    assertEquals(0, service.reconcileUnknownRedFlushes(InvoiceProviderQueryPort.unknownOnly(), 10));
    InvoiceProviderQueryPort stubPort = new InvoiceProviderQueryPort() {
      @Override
      public InvoiceQueryOutcome queryInvoiceIssue(long tenantId, String providerRequestNo) {
        return new InvoiceQueryOutcome("ISSUED", "INV-RECON-1", "BAIWANG", "BW-1",
            new BigDecimal("1200.00"), new BigDecimal("72.00"));
      }

      @Override
      public InvoiceQueryOutcome queryRedFlush(long tenantId, String providerRequestNo) {
        return new InvoiceQueryOutcome("SUCCEEDED", "INV-RED-RECON-1", "BAIWANG", "BW-R1",
            new BigDecimal("1200.00"), new BigDecimal("72.00"));
      }
    };
    assertEquals(1, service.reconcileUnknownInvoices(stubPort, 10));
    assertEquals(1, service.reconcileUnknownRedFlushes(stubPort, 10));
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT COUNT(1) FROM audit_log WHERE tenant_id = 10 AND action IN ('INVOICE_ISSUED', 'INVOICE_RED_FLUSHED', 'INVOICE_ISSUED_RECONCILED', 'INVOICE_RED_FLUSH_RECONCILED')")) {
      rs.next();
      assertEquals(5, rs.getInt(1));
    }
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT status FROM invoice_application WHERE id = 700")) {
      rs.next();
      assertEquals("ISSUED", rs.getString(1));
    }
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT status FROM invoice_red_flush_application WHERE id = 701")) {
      rs.next();
      assertEquals("SUCCEEDED", rs.getString(1));
    }
  }
}
