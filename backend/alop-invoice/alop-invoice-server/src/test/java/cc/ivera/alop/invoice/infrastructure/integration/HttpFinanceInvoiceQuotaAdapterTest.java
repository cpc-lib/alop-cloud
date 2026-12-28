package cc.ivera.alop.invoice.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import cc.ivera.alop.invoice.application.service.InvoiceQuotaReservationPort;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import cc.ivera.alop.invoice.interfaces.rest.AppInvoiceV1Controller;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class HttpFinanceInvoiceQuotaAdapterTest {

  @Test
  void reservesQuotaRejects409AndPropagatesConflictThroughAppControllerAndEnqueuesOutboxEvents() throws Exception {
    AtomicInteger reserveStatus = new AtomicInteger(200);
    AtomicInteger releaseCalls = new AtomicInteger(0);
    AtomicReference<String> seenToken = new AtomicReference<>("");
    AtomicReference<String> seenTenant = new AtomicReference<>("");
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/internal/v1/invoice-quota/reserve", ex -> {
      seenToken.set(ex.getRequestHeaders().getFirst(InternalTokenVerifier.HEADER_NAME));
      seenTenant.set(ex.getRequestHeaders().getFirst("X-Tenant-Id"));
      int code = reserveStatus.get();
      byte[] body = (code == 200
          ? "{\"code\":\"0\",\"data\":{\"status\":\"RESERVED\"}}"
          : "{\"code\":\"INVOICE_QUOTA_EXCEEDED\",\"message\":\"quota exceeded\"}")
          .getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(code, body.length);
      try (OutputStream os = ex.getResponseBody()) {
        os.write(body);
      }
    });
    server.createContext("/internal/v1/invoice-quota/release", ex -> {
      releaseCalls.incrementAndGet();
      byte[] body = "{\"code\":\"0\",\"data\":{\"status\":\"RELEASED\"}}".getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(200, body.length);
      try (OutputStream os = ex.getResponseBody()) {
        os.write(body);
      }
    });
    server.start();

    try {
      String base = "http://127.0.0.1:" + server.getAddress().getPort();
      HttpFinanceInvoiceQuotaAdapter adapter = new HttpFinanceInvoiceQuotaAdapter(base, "internal-tok-xyz");

      // 1. 200 OK reserve forwards X-Tenant-Id and X-Internal-Token
      adapter.reserveQuota(100L, 501L, 984101L, new BigDecimal("5520.00"));
      assertEquals("internal-tok-xyz", seenToken.get());
      assertEquals("100", seenTenant.get());

      // 2. 409 INVOICE_QUOTA_EXCEEDED throws BusinessException(409)
      reserveStatus.set(409);
      BusinessException conflict = assertThrows(BusinessException.class,
          () -> adapter.reserveQuota(100L, 502L, 984101L, new BigDecimal("100.00")));
      assertEquals(409, conflict.error().httpStatus());
      assertEquals("INVOICE_QUOTA_EXCEEDED", conflict.error().code());

      // 3. Full InvoiceService + AppInvoiceV1Controller + mq_outbox lifecycle
      JdbcDataSource ds = new JdbcDataSource();
      ds.setURL("jdbc:h2:mem:inv_outbox_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
      try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
        st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
        st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload CLOB NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
        st.execute("CREATE TABLE invoice_application (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, application_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, invoice_type VARCHAR(32) NOT NULL, title VARCHAR(256) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, submitted_by BIGINT NULL, submitted_at TIMESTAMP NULL, provider_request_no VARCHAR(128) NULL, version INT NOT NULL DEFAULT 0)");
        st.execute("CREATE TABLE invoice_application_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, application_id BIGINT NOT NULL, allocation_id BIGINT NOT NULL, requested_amount DECIMAL(18,2) NOT NULL)");
        st.execute("CREATE TABLE invoice (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_no VARCHAR(128) NOT NULL, application_id BIGINT NOT NULL, provider VARCHAR(32) NOT NULL, provider_invoice_id VARCHAR(128) NULL, invoice_type VARCHAR(32) NOT NULL, blue_or_red VARCHAR(8) NOT NULL, amount DECIMAL(18,2) NOT NULL, tax_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, issued_at TIMESTAMP NULL, pdf_file_id BIGINT NULL, ofd_file_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, created_by BIGINT NULL, updated_by BIGINT NULL)");
        st.execute("CREATE TABLE invoice_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_id BIGINT NOT NULL, item_name VARCHAR(256) NOT NULL, tax_rate DECIMAL(20,8) NULL, amount DECIMAL(18,2) NOT NULL, tax_amount DECIMAL(18,2) NOT NULL)");
        st.execute("CREATE TABLE invoice_relation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, source_invoice_id BIGINT NOT NULL, target_invoice_id BIGINT NOT NULL, relation_type VARCHAR(32) NOT NULL)");
        st.execute("CREATE TABLE invoice_provider_file (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_id BIGINT NOT NULL, provider VARCHAR(32) NOT NULL, provider_serial_no VARCHAR(128) NULL, pdf_url VARCHAR(1024) NULL, ofd_url VARCHAR(1024) NULL, xml_url VARCHAR(1024) NULL, img_urls VARCHAR(2048) NULL, url_source VARCHAR(32) NOT NULL DEFAULT 'QUERY_API', synced_at TIMESTAMP NOT NULL, expires_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
      }
      Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
      factory.setAccessible(true);
      InternalEventContext.Provider internalCtx = (InternalEventContext.Provider) factory.invoke(null, "alop-invoice");
      InvoiceService service = new InvoiceService(
          ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC(),
          null, new JdbcOutboxStore(), internalCtx);
      service.setQuotaReservationPort(adapter);
      AppInvoiceV1Controller controller = new AppInvoiceV1Controller(service);
      TenantContext tenant100 = new TenantContext(100L, 5001L, 1001L);

      // Duplicate/over-quota blocked cleanly as HTTP 409 (NOT 503)
      ResponseEntity<ApiEnvelope<AppInvoiceV1Controller.ApplicationCreatedResponse>> blocked = controller.applyInvoice(
          tenant100,
          new AppInvoiceV1Controller.AppInvoiceApplicationReq(
              "APP-DUP-1", null, "VAT_NORMAL", "星辰科技", new BigDecimal("5520.00"),
              List.of(new AppInvoiceV1Controller.AppInvoiceItemReq(984101L, new BigDecimal("5520.00")))),
          "trace-dup");
      assertEquals(HttpStatus.CONFLICT, blocked.getStatusCode());
      assertEquals("INVOICE_QUOTA_EXCEEDED", blocked.getBody().code());

      // Allowed apply -> issue -> red-flush writes all 3 domain events into mq_outbox
      reserveStatus.set(200);
      ResponseEntity<ApiEnvelope<AppInvoiceV1Controller.ApplicationCreatedResponse>> ok = controller.applyInvoice(
          tenant100,
          new AppInvoiceV1Controller.AppInvoiceApplicationReq(
              "APP-OK-1", null, "VAT_NORMAL", "星辰科技", new BigDecimal("5520.00"),
              List.of(new AppInvoiceV1Controller.AppInvoiceItemReq(984101L, new BigDecimal("5520.00")))),
          "trace-ok");
      assertEquals(HttpStatus.OK, ok.getStatusCode());
      long appId = ok.getBody().data().applicationId();
      InvoiceService.IssuedBlueInvoiceResult issued =
          service.issueBlueInvoiceFromApplication(100L, appId, 0, "INV-OUTBOX-1", "NUONUO", null, 1001L);
      service.redFlushInvoice(100L, issued.invoiceId(), 0, "RED-OUTBOX-1");

      List<String> eventTypes = new ArrayList<>();
      try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
           ResultSet rs = st.executeQuery("SELECT event_type FROM mq_outbox ORDER BY id ASC")) {
        while (rs.next()) {
          eventTypes.add(rs.getString(1));
        }
      }
      assertEquals(List.of(
          InvoiceService.EVENT_APPLICATION_SUBMITTED,
          InvoiceService.EVENT_INVOICE_ISSUED,
          InvoiceService.EVENT_INVOICE_RED_FLUSHED), eventTypes);

      // Compensating release invoked cleanly
      InvoiceQuotaReservationPort.noop().releaseQuotaBestEffort(100L, 1L);
      adapter.releaseQuotaBestEffort(100L, 999L);
      assertTrue(releaseCalls.get() == 1);
    } finally {
      server.stop(0);
    }
  }
}
