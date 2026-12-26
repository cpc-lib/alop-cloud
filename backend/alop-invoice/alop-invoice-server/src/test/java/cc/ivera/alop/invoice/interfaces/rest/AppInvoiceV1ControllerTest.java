package cc.ivera.alop.invoice.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppInvoiceV1ControllerTest {

  @Test
  void appliesForInvoiceAndListsMyInvoices() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_inv_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE invoice_application (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, application_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, invoice_type VARCHAR(32) NOT NULL, title VARCHAR(256) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, submitted_by BIGINT NULL, submitted_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE invoice (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_no VARCHAR(128) NOT NULL, application_id BIGINT NOT NULL, provider VARCHAR(32) NOT NULL, invoice_type VARCHAR(32) NOT NULL, blue_or_red VARCHAR(8) NOT NULL, amount DECIMAL(18,2) NOT NULL, tax_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, issued_at TIMESTAMP NULL, pdf_file_id BIGINT NULL, ofd_file_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO invoice VALUES (801, 10, 'INV-801', 1, 'BAIWANG', 'VAT_NORMAL', 'BLUE', 1000.00, 60.00, 'ISSUED', CURRENT_TIMESTAMP, NULL, NULL, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO invoice_application VALUES (1, 10, 'INVAPP-SEED', 300, 'VAT_NORMAL', 'Acme Ltd', 1000.00, 'ISSUED', 300, CURRENT_TIMESTAMP, 0)");
    }

    InvoiceService service = new InvoiceService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    AppInvoiceV1Controller controller = new AppInvoiceV1Controller(service, ds);

    TenantContext t10 = new TenantContext(10L, 100L, 300L);
    ResponseEntity<ApiEnvelope<AppInvoiceV1Controller.ApplicationCreatedResponse>> applied = controller.applyInvoice(
        t10,
        new AppInvoiceV1Controller.AppInvoiceApplicationReq(
            "INVAPP-APP-01", 300L, "VAT_NORMAL", "Acme Ltd", null,
            List.of(new AppInvoiceV1Controller.AppInvoiceItemReq(1L, new BigDecimal("1000.00")))),
        "t1");
    assertEquals(HttpStatus.OK, applied.getStatusCode());
    assertEquals("0", applied.getBody().code());

    ResponseEntity<ApiEnvelope<List<AppInvoiceV1Controller.CustomerInvoiceItem>>> list = controller.listMyInvoices(t10, "t2");
    assertEquals(HttpStatus.OK, list.getStatusCode());
    List<AppInvoiceV1Controller.CustomerInvoiceItem> items = list.getBody().data();
    assertEquals(1, items.size());
    assertEquals("INV-801", items.get(0).invoiceNo());

    // Same-tenant different customer MUST NOT see another customer's invoices
    TenantContext otherSameTenant = new TenantContext(10L, 101L, 999L);
    List<AppInvoiceV1Controller.CustomerInvoiceItem> otherItems = controller.listMyInvoices(otherSameTenant, "t3").getBody().data();
    assertEquals(0, otherItems.size());
  }
}
