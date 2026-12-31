package cc.ivera.alop.invoice;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.security.CallbackReplayGuard;
import cc.ivera.alop.framework.security.CallbackSecretResolver;
import cc.ivera.alop.framework.security.InMemoryCallbackReplayGuard;
import cc.ivera.alop.invoice.application.service.InvoiceProviderQueryPort;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import cc.ivera.alop.invoice.domain.providerconfig.TenantInvoiceProviderConfig;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoCallbackKeyResolver;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoInvoiceProviderAdapter;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoPdfFetcher;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoPdfUrlValidator;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoSignUtil;
import cc.ivera.alop.invoice.interfaces.rest.InvoiceCallbackV1Controller;
import cc.ivera.alop.invoice.interfaces.rest.InvoiceCallbackV1Controller.InvoiceCallbackBinding;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class NuonuoMultiTenantInvoiceTest {

  @Test
  void computesDeterministicNuonuoHmacSha1Base64Sign() {
    String signString = NuonuoSignUtil.buildSignString("AK123", "sen-1", "998877", "1700000000", "{\"a\":1}");
    assertEquals("a=services&l=v1&p=open&k=AK123&i=sen-1&n=998877&t=1700000000&f={\"a\":1}", signString);
    String s1 = NuonuoSignUtil.sign("AK123", "SECRET_XYZ", "sen-1", "998877", "1700000000", "{\"a\":1}");
    String s2 = NuonuoSignUtil.sign("AK123", "SECRET_XYZ", "sen-1", "998877", "1700000000", "{\"a\":1}");
    assertEquals(s1, s2);
    assertTrue(!s1.isBlank());
  }

  @Test
  void rejectsPlaintextSecretsInTenantInvoiceProviderConfig() {
    assertThrows(IllegalArgumentException.class, () -> new TenantInvoiceProviderConfig(
        1L, 100L, "NUONUO", "TENANT_DIRECT", "91310000MA1TEST001", "示例公司",
        "APP-1", "sk_live_plaintext", null, null, null, "ACTIVE", Instant.now(), null));
    TenantInvoiceProviderConfig cfg = new TenantInvoiceProviderConfig(
        1L, 100L, "NUONUO", "TENANT_DIRECT", "91310000MA1TEST001", "示例公司",
        "APP-1", "secret://t100/nuonuo-secret", "secret://t100/nuonuo-token", "secret://t100/nuonuo-cb",
        "张会计", "ACTIVE", Instant.parse("2025-01-01T00:00:00Z"), null);
    assertTrue(cfg.isTenantDirect());
    assertTrue(cfg.effectiveAt(Instant.parse("2026-01-01T00:00:00Z")));
  }

  @Test
  void isolatesTenantDirectInvoiceCallbackKeysAndChecksTaxNum() {
    Map<String, InvoiceCallbackBinding> bindings = Map.of(
        "INV-A-1", new InvoiceCallbackBinding(100L, "TENANT_DIRECT", "91310000AAA", "secret://t100/cb"),
        "INV-C-1", new InvoiceCallbackBinding(300L, "TENANT_DIRECT", "91310000CCC", "secret://t300/missing"));
    NuonuoCallbackKeyResolver resolver = NuonuoCallbackKeyResolver.fromMap(Map.of(
        "secret://t100/cb", "tenant-a-invoice-secret",
        "secret://t200/cb", "tenant-b-invoice-secret"));
    InvoiceCallbackV1Controller controller = new InvoiceCallbackV1Controller(
        orderNo -> Optional.ofNullable(bindings.get(orderNo)),
        resolver,
        "platform-isv-secret",
        (binding, payload) -> new InvoiceCallbackV1Controller.CallbackResult("200", "accepted", binding.tenantId(), "ACCEPTED"));

    String bodyA = "{\"orderNo\":\"INV-A-1\",\"salerTaxNum\":\"91310000AAA\",\"invoiceNo\":\"263100000001\"}";

    // 1. Cross-tenant forgery (Tenant B secret) -> 403
    String sigB = InvoiceCallbackV1Controller.hmacSha256Hex("tenant-b-invoice-secret", bodyA);
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> forged = controller.nuonuoCallback(sigB, bodyA);
    assertEquals(HttpStatus.FORBIDDEN, forged.getStatusCode());
    assertEquals("INVALID_SIGNATURE", forged.getBody().code());

    // 2. Platform secret fallback blocked on TENANT_DIRECT order -> 403
    String sigPlat = InvoiceCallbackV1Controller.hmacSha256Hex("platform-isv-secret", bodyA);
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> fallback = controller.nuonuoCallback(sigPlat, bodyA);
    assertEquals(HttpStatus.FORBIDDEN, fallback.getStatusCode());

    // 3. Unconfigured tenant callbackSecretRef fails closed -> 503
    String bodyC = "{\"orderNo\":\"INV-C-1\",\"salerTaxNum\":\"91310000CCC\"}";
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> unconf = controller.nuonuoCallback(sigPlat, bodyC);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unconf.getStatusCode());
    assertEquals("CALLBACK_VERIFIER_NOT_CONFIGURED", unconf.getBody().code());

    // 4. Mismatched salerTaxNum even with valid signature -> 403 TAX_NUM_MISMATCH
    String wrongTaxBody = "{\"orderNo\":\"INV-A-1\",\"salerTaxNum\":\"91310000BBB\",\"invoiceNo\":\"263100000001\"}";
    String sigWrongTax = InvoiceCallbackV1Controller.hmacSha256Hex("tenant-a-invoice-secret", wrongTaxBody);
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> taxMismatch = controller.nuonuoCallback(sigWrongTax, wrongTaxBody);
    assertEquals(HttpStatus.FORBIDDEN, taxMismatch.getStatusCode());
    assertEquals("TAX_NUM_MISMATCH", taxMismatch.getBody().code());

    // 5. Valid Tenant A callback -> 200 OK
    String sigA = InvoiceCallbackV1Controller.hmacSha256Hex("tenant-a-invoice-secret", bodyA);
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> ok = controller.nuonuoCallback(sigA, bodyA);
    assertEquals(HttpStatus.OK, ok.getStatusCode());
    assertEquals(100L, ok.getBody().tenantId());
  }

  @Test
  void sendsUserTaxAccessTokenAndNuonuoSignAndMapsResult() throws Exception {
    AtomicReference<String> seenTax = new AtomicReference<>("");
    AtomicReference<String> seenMethod = new AtomicReference<>("");
    AtomicReference<String> seenSign = new AtomicReference<>("");
    AtomicReference<String> seenToken = new AtomicReference<>("");
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/open/v1/services", ex -> {
      seenTax.set(ex.getRequestHeaders().getFirst("userTax"));
      seenMethod.set(ex.getRequestHeaders().getFirst("method"));
      seenSign.set(ex.getRequestHeaders().getFirst("X-Nuonuo-Sign"));
      seenToken.set(ex.getRequestHeaders().getFirst("accessToken"));
      byte[] resp = """
          {"code":"E0000","result":[{"serialNo":"SER-1","status":"2","elecInvoiceNumber":"263100009999","exTaxAmount":"100.00","taxAmount":"6.00","pdfUrl":"https://inv.jss.com.cn/fp/263100009999.pdf","ofdUrl":"https://inv.jss.com.cn/fp/263100009999.ofd","xmlUrl":"https://inv.jss.com.cn/fp/263100009999.xml","imgUrls":"https://nnfp.jss.com.cn/img/1.png"}]}
          """.getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(200, resp.length);
      try (OutputStream os = ex.getResponseBody()) {
        os.write(resp);
      }
    });
    server.start();
    try {
      String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/open/v1/services";
      TenantInvoiceProviderConfig cfg = new TenantInvoiceProviderConfig(
          1L, 100L, "NUONUO", "ISV_OAUTH", "91310000AAA", "示例租户",
          null, "secret://platform/nuonuo-secret", "secret://t100/nuonuo-token", null,
          "开票员", "ACTIVE", Instant.parse("2025-01-01T00:00:00Z"), null);
      NuonuoInvoiceProviderAdapter adapter = new NuonuoInvoiceProviderAdapter(
          endpoint, "PLAT_AK", "secret://platform/nuonuo-secret",
          tid -> tid == 100L ? Optional.of(cfg) : Optional.empty(),
          NuonuoCallbackKeyResolver.fromMap(Map.of(
              "secret://platform/nuonuo-secret", "plat-sec",
              "secret://t100/nuonuo-token", "tok-t100")),
          Clock.systemUTC());

      InvoiceProviderQueryPort.InvoiceQueryOutcome out = adapter.queryInvoiceIssue(100L, "SER-1");
      assertEquals("ISSUED", out.status());
      assertEquals("263100009999", out.invoiceNo());
      assertEquals("https://inv.jss.com.cn/fp/263100009999.pdf", out.pdfUrl());
      assertEquals("https://inv.jss.com.cn/fp/263100009999.ofd", out.ofdUrl());
      assertEquals("https://inv.jss.com.cn/fp/263100009999.xml", out.xmlUrl());
      assertEquals("https://nnfp.jss.com.cn/img/1.png", out.imgUrls());
      assertEquals("91310000AAA", seenTax.get());
      assertEquals(NuonuoInvoiceProviderAdapter.METHOD_QUERY_RESULT, seenMethod.get());
      assertEquals("tok-t100", seenToken.get());
      assertTrue(seenSign.get() != null && !seenSign.get().isBlank());

      // Unconfigured tenant returns UNKNOWN without calling upstream
      assertEquals("UNKNOWN", adapter.queryInvoiceIssue(999L, "SER-X").status());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void enforcesStrictOfficialNuonuoDomainAllowlistForSsrfProtection() {
    NuonuoPdfUrlValidator validator = new NuonuoPdfUrlValidator();
    assertTrue(validator.isAllowed("https://inv.jss.com.cn/fp/demo.pdf"));
    assertTrue(validator.isAllowed("https://nnfp.jss.com.cn/group1/M00/demo.pdf"));
    assertTrue(validator.isAllowed("https://cdn.nuonuo.com/elec/demo.ofd"));
    assertTrue(validator.isAllowed("https://sandbox.nuonuocs.cn/fp/demo.xml"));
    assertTrue(validator.isAllowed("https://fp.kailingteck.com/demo.pdf"));

    assertFalse(validator.isAllowed("http://inv.jss.com.cn/fp/demo.pdf"));
    assertFalse(validator.isAllowed("http://169.254.169.254/latest/meta-data/"));
    assertFalse(validator.isAllowed("https://evil.example.com/inv.jss.com.cn.pdf"));
    assertFalse(validator.isAllowed("https://user:pass@inv.jss.com.cn/fp/demo.pdf"));
    assertFalse(validator.isAllowed("file:///etc/passwd"));
    assertThrows(IllegalArgumentException.class,
        () -> validator.requireAllowed("https://attacker.test/fake.pdf", "pdfUrl"));
  }

  @Test
  void proxiesOfficialNuonuoPdfAutoRefreshesExpiredUrlAndHandlesCallbackSync() throws Exception {
    byte[] officialPdfV1 = "%PDF-1.4\n%NUONUO-OFFICIAL-V1\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);
    byte[] officialPdfV2 = "%PDF-1.4\n%NUONUO-OFFICIAL-REFRESHED-V2\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);
    AtomicInteger refreshCalls = new AtomicInteger(0);
    HttpServer pdfServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    pdfServer.createContext("/fp/v1.pdf", ex -> {
      ex.getResponseHeaders().set("Content-Type", "application/pdf");
      ex.sendResponseHeaders(200, officialPdfV1.length);
      try (OutputStream os = ex.getResponseBody()) {
        os.write(officialPdfV1);
      }
    });
    pdfServer.createContext("/fp/expired.pdf", ex -> ex.sendResponseHeaders(410, -1));
    pdfServer.createContext("/fp/v2.pdf", ex -> {
      ex.getResponseHeaders().set("Content-Type", "application/pdf");
      ex.sendResponseHeaders(200, officialPdfV2.length);
      try (OutputStream os = ex.getResponseBody()) {
        os.write(officialPdfV2);
      }
    });
    pdfServer.createContext("/fp/broken.pdf", ex -> ex.sendResponseHeaders(500, -1));
    pdfServer.start();

    try {
      String base = "http://127.0.0.1:" + pdfServer.getAddress().getPort();
      JdbcDataSource ds = new JdbcDataSource();
      ds.setURL("jdbc:h2:mem:nuonuo_pdf_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
      try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
        st.execute("CREATE TABLE invoice_application (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, application_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, invoice_type VARCHAR(32) NOT NULL, title VARCHAR(256) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, submitted_by BIGINT NULL, submitted_at TIMESTAMP NULL, provider_request_no VARCHAR(128) NULL, version INT NOT NULL DEFAULT 0)");
        st.execute("CREATE TABLE invoice_application_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, application_id BIGINT NOT NULL, allocation_id BIGINT NOT NULL, requested_amount DECIMAL(18,2) NOT NULL)");
        st.execute("CREATE TABLE invoice (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_no VARCHAR(128) NOT NULL, application_id BIGINT NOT NULL, provider VARCHAR(32) NOT NULL, provider_invoice_id VARCHAR(128) NULL, invoice_type VARCHAR(32) NOT NULL, blue_or_red VARCHAR(8) NOT NULL, amount DECIMAL(18,2) NOT NULL, tax_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, issued_at TIMESTAMP NULL, pdf_file_id BIGINT NULL, ofd_file_id BIGINT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, created_by BIGINT NULL, updated_by BIGINT NULL)");
        st.execute("CREATE TABLE invoice_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_id BIGINT NOT NULL, item_name VARCHAR(256) NOT NULL, tax_rate DECIMAL(20,8) NULL, amount DECIMAL(18,2) NOT NULL, tax_amount DECIMAL(18,2) NOT NULL)");
        st.execute("CREATE TABLE invoice_provider_file (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, invoice_id BIGINT NOT NULL, provider VARCHAR(32) NOT NULL, provider_serial_no VARCHAR(128) NULL, pdf_url VARCHAR(1024) NULL, ofd_url VARCHAR(1024) NULL, xml_url VARCHAR(1024) NULL, img_urls VARCHAR(2048) NULL, url_source VARCHAR(32) NOT NULL DEFAULT 'QUERY_API', synced_at TIMESTAMP NOT NULL, expires_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
        st.execute("CREATE TABLE tenant_invoice_provider_config (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, provider_code VARCHAR(32) NOT NULL, auth_mode VARCHAR(32) NOT NULL, saler_tax_num VARCHAR(32) NOT NULL, saler_name VARCHAR(256) NOT NULL, app_key VARCHAR(128) NULL, credential_ref VARCHAR(256) NULL, token_ref VARCHAR(256) NULL, callback_secret_ref VARCHAR(256) NULL, default_clerk VARCHAR(64) NULL, status VARCHAR(32) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL)");
        st.execute("INSERT INTO invoice_application VALUES (10, 100, 'ORDER-NN-01', 1001, 'VAT_NORMAL_E', '星辰科技', 6000.00, 'ISSUED', 1001, CURRENT_TIMESTAMP, 'SER-NN-01', 1)");
        st.execute("INSERT INTO invoice VALUES (20, 100, 'INV-NN-01', 10, 'NUONUO', 'SER-NN-01', 'VAT_NORMAL_E', 'BLUE', 6000.00, 339.62, 'ISSUED', CURRENT_TIMESTAMP, NULL, NULL, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 1001, 1001)");
        st.execute("INSERT INTO tenant_invoice_provider_config VALUES (1, 100, 'NUONUO', 'ISV_OAUTH', '91310000AAA', '云杉资管', NULL, 'secret://platform/nuonuo-app-secret', 'secret://platform/nuonuo-access-token', NULL, '开票员', 'ACTIVE', CURRENT_TIMESTAMP, NULL)");
      }

      NuonuoPdfUrlValidator testValidator = new NuonuoPdfUrlValidator("127.0.0.1", true);
      NuonuoPdfFetcher fetcher = new NuonuoPdfFetcher(testValidator, Duration.ofSeconds(3));
      InvoiceProviderQueryPort refreshPort = new InvoiceProviderQueryPort() {
        @Override
        public InvoiceQueryOutcome queryInvoiceIssue(long tenantId, String providerRequestNo) {
          refreshCalls.incrementAndGet();
          return new InvoiceQueryOutcome(
              "ISSUED", "INV-NN-01", "NUONUO", "SER-NN-01",
              new BigDecimal("6000.00"), new BigDecimal("339.62"),
              base + "/fp/v2.pdf", base + "/fp/v2.ofd", base + "/fp/v2.xml", null);
        }

        @Override
        public InvoiceQueryOutcome queryRedFlush(long tenantId, String providerRequestNo) {
          return InvoiceQueryOutcome.unknown();
        }
      };

      InvoiceService service = new InvoiceService(ds, new AtomicLong(500L)::incrementAndGet, Clock.systemUTC());
      service.configureNuonuoIntegration(refreshPort, fetcher, false);

      // 1. Verified Nuonuo webhook callback persists official pdfUrl/ofdUrl/xmlUrl into invoice_provider_file
      InvoiceCallbackV1Controller cbController = new InvoiceCallbackV1Controller(
          service::lookupNuonuoCallbackBinding,
          NuonuoCallbackKeyResolver.noop(),
          "plat-cb-secret",
          service::handleVerifiedNuonuoCallback);
      String cbBody = "{\"orderNo\":\"ORDER-NN-01\",\"salerTaxNum\":\"91310000AAA\",\"serialNo\":\"SER-NN-01\","
          + "\"pdfUrl\":\"" + base + "/fp/v1.pdf\",\"ofdUrl\":\"" + base + "/fp/v1.ofd\",\"xmlUrl\":\"" + base + "/fp/v1.xml\"}";
      String cbSig = InvoiceCallbackV1Controller.hmacSha256Hex("plat-cb-secret", cbBody);
      ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> cbResp = cbController.nuonuoCallback(cbSig, cbBody);
      assertEquals(HttpStatus.OK, cbResp.getStatusCode());
      assertEquals("SYNCED", cbResp.getBody().status());

      // 2. Customer PDF download streams exact Nuonuo official PDF bytes
      InvoiceService.InvoicePdfDocument doc1 = service.renderInvoicePdfForCustomer(100L, 1001L, 20L);
      assertEquals(InvoiceService.PDF_SOURCE_NUONUO, doc1.source());
      assertEquals(base + "/fp/v1.pdf", doc1.officialPdfUrl());
      assertArrayEquals(officialPdfV1, doc1.content());

      // 3. Expired Nuonuo URL (410) auto-refreshes once via queryInvoiceResult and returns fresh official PDF
      service.syncNuonuoFileUrls(100L, 20L, "SER-NN-01", base + "/fp/expired.pdf", null, null, null);
      InvoiceService.InvoicePdfDocument doc2 = service.renderInvoicePdfForCustomer(100L, 1001L, 20L);
      assertEquals(1, refreshCalls.get());
      assertEquals(InvoiceService.PDF_SOURCE_NUONUO, doc2.source());
      assertEquals(base + "/fp/v2.pdf", doc2.officialPdfUrl());
      assertArrayEquals(officialPdfV2, doc2.content());

      // 4. Upstream 500 with fallbackLocalPdf=false fails closed with 502 NUONUO_PDF_UNAVAILABLE
      service.syncNuonuoFileUrls(100L, 20L, "SER-NN-01", base + "/fp/broken.pdf", null, null, null);
      BusinessException ex = assertThrows(BusinessException.class,
          () -> service.renderInvoicePdfForCustomer(100L, 1001L, 20L));
      assertEquals(502, ex.error().httpStatus());
      assertEquals("NUONUO_PDF_UNAVAILABLE", ex.error().code());
    } finally {
      pdfServer.stop(0);
    }
  }

  @Test
  void enforcesTimestampWindowNonceReplayGuardAndRetryableReleaseOnNuonuoCallback() {
    Instant now = Instant.parse("2026-12-30T10:00:00Z");
    Clock fixedClock = Clock.fixed(now, java.time.ZoneOffset.UTC);
    String tsNow = String.valueOf(now.getEpochSecond());
    String tsExpired = String.valueOf(now.minusSeconds(600).getEpochSecond());
    InvoiceCallbackBinding binding = new InvoiceCallbackBinding(100L, "ISV_OAUTH", "91310000AAA", null);
    CallbackSecretResolver secretResolver = CallbackSecretResolver.fromCsv("sec-v2", "sec-v1", "k1=sec-v1,k2=sec-v2");
    AtomicInteger invocations = new AtomicInteger(0);
    AtomicReference<Boolean> failNext = new AtomicReference<>(false);

    InvoiceCallbackV1Controller controller = new InvoiceCallbackV1Controller(
        orderNo -> "ORDER-REPLAY-1".equals(orderNo) ? Optional.of(binding) : Optional.empty(),
        NuonuoCallbackKeyResolver.noop(),
        secretResolver,
        (b, payload) -> {
          invocations.incrementAndGet();
          if (Boolean.TRUE.equals(failNext.get())) {
            throw new IllegalStateException("transient DB hiccup");
          }
          return new InvoiceCallbackV1Controller.CallbackResult("200", "accepted", b.tenantId(), "SYNCED");
        },
        true,
        300L,
        fixedClock,
        new InMemoryCallbackReplayGuard(1000, fixedClock));

    String body = "{\"orderNo\":\"ORDER-REPLAY-1\",\"salerTaxNum\":\"91310000AAA\"}";

    // 1. Missing timestamp when requireTimestamp=true -> 403 TIMESTAMP_REQUIRED
    String legacySig = InvoiceCallbackV1Controller.hmacSha256Hex("sec-v2", body);
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> noTs =
        controller.nuonuoCallback(legacySig, null, null, null, body);
    assertEquals(HttpStatus.FORBIDDEN, noTs.getStatusCode());
    assertEquals("TIMESTAMP_REQUIRED", noTs.getBody().code());

    // 2. Expired timestamp -> 403 TIMESTAMP_EXPIRED
    String expiredSig = InvoiceCallbackV1Controller.hmacSha256Hex("sec-v2", tsExpired + ".n1." + body);
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> expired =
        controller.nuonuoCallback(expiredSig, tsExpired, "n1", "k2", body);
    assertEquals(HttpStatus.FORBIDDEN, expired.getStatusCode());
    assertEquals("TIMESTAMP_EXPIRED", expired.getBody().code());

    // 3. Transient 503 releases nonce so provider retry succeeds
    failNext.set(true);
    String retrySig = InvoiceCallbackV1Controller.hmacSha256Hex("sec-v1", tsNow + ".nonce-retry." + body);
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> transientErr =
        controller.nuonuoCallback(retrySig, tsNow, "nonce-retry", "k1", body);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, transientErr.getStatusCode());
    assertEquals("INVOICE_CALLBACK_UNAVAILABLE", transientErr.getBody().code());

    failNext.set(false);
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> retryOk =
        controller.nuonuoCallback(retrySig, tsNow, "nonce-retry", "k1", body);
    assertEquals(HttpStatus.OK, retryOk.getStatusCode());
    assertEquals(2, invocations.get());

    // 4. Replaying the same nonce after 200 -> 403 REPLAY_DETECTED
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> replayed =
        controller.nuonuoCallback(retrySig, tsNow, "nonce-retry", "k1", body);
    assertEquals(HttpStatus.FORBIDDEN, replayed.getStatusCode());
    assertEquals("REPLAY_DETECTED", replayed.getBody().code());
    assertEquals(2, invocations.get());

    // 5. Replay store outage fails closed -> 503 REPLAY_STORE_UNAVAILABLE
    CallbackReplayGuard failingGuard = new CallbackReplayGuard() {
      @Override
      public boolean tryAcquire(String key, Duration ttl) {
        throw new CallbackReplayStoreException("redis down");
      }

      @Override
      public void release(String key) {}
    };
    InvoiceCallbackV1Controller failClosedCtrl = new InvoiceCallbackV1Controller(
        orderNo -> Optional.of(binding),
        NuonuoCallbackKeyResolver.noop(),
        secretResolver,
        (b, payload) -> InvoiceCallbackV1Controller.CallbackResult.accepted(),
        true,
        300L,
        fixedClock,
        failingGuard);
    String sigOutage = InvoiceCallbackV1Controller.hmacSha256Hex("sec-v2", tsNow + ".nonce-outage." + body);
    ResponseEntity<InvoiceCallbackV1Controller.CallbackResult> storeDown =
        failClosedCtrl.nuonuoCallback(sigOutage, tsNow, "nonce-outage", "k2", body);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, storeDown.getStatusCode());
    assertEquals("REPLAY_STORE_UNAVAILABLE", storeDown.getBody().code());
  }
}
