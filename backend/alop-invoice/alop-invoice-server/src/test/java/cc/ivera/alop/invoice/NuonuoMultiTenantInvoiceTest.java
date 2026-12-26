package cc.ivera.alop.invoice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.invoice.application.service.InvoiceProviderQueryPort;
import cc.ivera.alop.invoice.domain.providerconfig.TenantInvoiceProviderConfig;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoCallbackKeyResolver;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoInvoiceProviderAdapter;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoSignUtil;
import cc.ivera.alop.invoice.interfaces.rest.InvoiceCallbackV1Controller;
import cc.ivera.alop.invoice.interfaces.rest.InvoiceCallbackV1Controller.InvoiceCallbackBinding;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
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
          {"code":"E0000","result":[{"serialNo":"SER-1","status":"2","elecInvoiceNumber":"263100009999","exTaxAmount":"100.00","taxAmount":"6.00"}]}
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
}
