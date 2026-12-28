package cc.ivera.alop.invoice.infrastructure.integration.nuonuo;

import cc.ivera.alop.invoice.application.service.InvoiceProviderQueryPort;
import cc.ivera.alop.invoice.domain.providerconfig.TenantInvoiceProviderConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Multi-tenant Nuonuo Open Platform adapter supporting both {@code ISV_OAUTH} (platform app +
 * per-tenant {@code userTax} OAuth2 token) and {@code TENANT_DIRECT} (tenant-owned appKey/secret).
 *
 * <p>Never blindly retries mutations and always returns {@code UNKNOWN} on timeout or ambiguous upstream responses.
 */
public class NuonuoInvoiceProviderAdapter implements InvoiceProviderQueryPort {

  public static final String METHOD_REQUEST_BILLING = "nuonuo.OpeMplatform.requestBillingNew";
  public static final String METHOD_QUERY_RESULT = "nuonuo.OpeMplatform.queryInvoiceResult";
  public static final String METHOD_FAST_RED = "nuonuo.OpeMplatform.fastInvoiceRed";

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final SecureRandom RANDOM = new SecureRandom();

  private final String endpointUrl;
  private final String platformAppKey;
  private final String platformAppSecretRef;
  private final Function<Long, Optional<TenantInvoiceProviderConfig>> configLookup;
  private final NuonuoCallbackKeyResolver secretResolver;
  private final Clock clock;
  private final HttpClient httpClient;

  public NuonuoInvoiceProviderAdapter(
      String endpointUrl,
      String platformAppKey,
      String platformAppSecretRef,
      Function<Long, Optional<TenantInvoiceProviderConfig>> configLookup,
      NuonuoCallbackKeyResolver secretResolver,
      Clock clock) {
    this(endpointUrl, platformAppKey, platformAppSecretRef, configLookup, secretResolver, clock,
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
  }

  NuonuoInvoiceProviderAdapter(
      String endpointUrl,
      String platformAppKey,
      String platformAppSecretRef,
      Function<Long, Optional<TenantInvoiceProviderConfig>> configLookup,
      NuonuoCallbackKeyResolver secretResolver,
      Clock clock,
      HttpClient httpClient) {
    this.endpointUrl = endpointUrl == null ? "" : endpointUrl.trim();
    this.platformAppKey = platformAppKey == null ? "" : platformAppKey.trim();
    this.platformAppSecretRef = platformAppSecretRef == null ? "" : platformAppSecretRef.trim();
    this.configLookup = Objects.requireNonNull(configLookup, "configLookup must not be null");
    this.secretResolver = Objects.requireNonNull(secretResolver, "secretResolver must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public InvoiceQueryOutcome queryInvoiceIssue(long tenantId, String providerRequestNo) {
    return executeQuery(tenantId, providerRequestNo, true);
  }

  @Override
  public InvoiceQueryOutcome queryRedFlush(long tenantId, String providerRequestNo) {
    return executeQuery(tenantId, providerRequestNo, false);
  }

  /** Submits a Nuonuo digital invoice issue request ({@code nuonuo.OpeMplatform.requestBillingNew}). */
  public Optional<String> submitInvoiceIssue(long tenantId, Map<String, Object> orderPayload) {
    try {
      String rawBody = MAPPER.writeValueAsString(orderPayload);
      HttpResponse<String> resp = invokeService(tenantId, METHOD_REQUEST_BILLING, rawBody);
      if (resp == null || resp.statusCode() != 200 || resp.body() == null) {
        return Optional.empty();
      }
      JsonNode root = MAPPER.readTree(resp.body());
      if (!"E0000".equals(root.path("code").asText(""))) {
        return Optional.empty();
      }
      String serialNum = root.path("result").path("invoiceSerialNum").asText("").trim();
      return serialNum.isEmpty() ? Optional.empty() : Optional.of(serialNum);
    } catch (Exception ex) {
      return Optional.empty();
    }
  }

  /** Submits a Nuonuo one-step digital red-flush request ({@code nuonuo.OpeMplatform.fastInvoiceRed}). */
  public Optional<String> submitFastRedFlush(long tenantId, Map<String, Object> redPayload) {
    try {
      String rawBody = MAPPER.writeValueAsString(redPayload);
      HttpResponse<String> resp = invokeService(tenantId, METHOD_FAST_RED, rawBody);
      if (resp == null || resp.statusCode() != 200 || resp.body() == null) {
        return Optional.empty();
      }
      JsonNode root = MAPPER.readTree(resp.body());
      if (!"E0000".equals(root.path("code").asText(""))) {
        return Optional.empty();
      }
      String serialNum = root.path("result").path("invoiceSerialNum").asText("").trim();
      return serialNum.isEmpty() ? Optional.empty() : Optional.of(serialNum);
    } catch (Exception ex) {
      return Optional.empty();
    }
  }

  private InvoiceQueryOutcome executeQuery(long tenantId, String providerRequestNo, boolean requireInvoiceNo) {
    if (providerRequestNo == null || providerRequestNo.isBlank()) {
      return InvoiceQueryOutcome.unknown();
    }
    try {
      String rawBody = MAPPER.writeValueAsString(Map.of(
          "serialNos", new String[]{providerRequestNo.trim()},
          "isOfferInvoiceDetail", "0"));
      HttpResponse<String> resp = invokeService(tenantId, METHOD_QUERY_RESULT, rawBody);
      if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
        return InvoiceQueryOutcome.unknown();
      }
      JsonNode root = MAPPER.readTree(resp.body());
      if (!"E0000".equals(root.path("code").asText(""))) {
        return InvoiceQueryOutcome.unknown();
      }
      JsonNode arr = root.path("result");
      if (!arr.isArray() || arr.isEmpty()) {
        return InvoiceQueryOutcome.unknown();
      }
      JsonNode item = arr.get(0);
      String statusCode = item.path("status").asText("");
      // Nuonuo status: 2=开票完成, 22=开票失败, 24=开票失败(驳回)
      if (!"2".equals(statusCode) && !"22".equals(statusCode) && !"24".equals(statusCode)) {
        return InvoiceQueryOutcome.unknown();
      }
      String invoiceNo = item.path("invoiceNo").asText("").trim();
      if (invoiceNo.isEmpty()) {
        invoiceNo = item.path("elecInvoiceNumber").asText("").trim();
      }
      if ("2".equals(statusCode)) {
        if (requireInvoiceNo && invoiceNo.isEmpty()) {
          return InvoiceQueryOutcome.unknown();
        }
        BigDecimal amt = item.hasNonNull("orderAmount")
            ? new BigDecimal(item.path("orderAmount").asText())
            : (item.hasNonNull("exTaxAmount") ? new BigDecimal(item.path("exTaxAmount").asText()) : null);
        BigDecimal tax = item.hasNonNull("taxAmount") ? new BigDecimal(item.path("taxAmount").asText()) : null;
        String pdfUrl = firstNonBlank(item, "pdfUrl", "c_url", "invoicePdfUrl");
        String ofdUrl = firstNonBlank(item, "ofdUrl", "invoiceOfdUrl");
        String xmlUrl = firstNonBlank(item, "xmlUrl", "invoiceXmlUrl");
        String imgUrls = firstNonBlank(item, "imgUrls", "pictureUrl");
        String serialNo = firstNonBlank(item, "serialNo", "invoiceSerialNum");
        String mappedStatus = requireInvoiceNo ? "ISSUED" : "SUCCEEDED";
        return new InvoiceQueryOutcome(
            mappedStatus, invoiceNo.isEmpty() ? null : invoiceNo,
            TenantInvoiceProviderConfig.PROVIDER_NUONUO,
            serialNo, amt, tax, pdfUrl, ofdUrl, xmlUrl, imgUrls);
      }
      return new InvoiceQueryOutcome("FAILED", null, TenantInvoiceProviderConfig.PROVIDER_NUONUO,
          firstNonBlank(item, "serialNo", "invoiceSerialNum"), null, null);
    } catch (Exception ex) {
      return InvoiceQueryOutcome.unknown();
    }
  }

  private static String firstNonBlank(JsonNode node, String... fieldNames) {
    for (String f : fieldNames) {
      if (node.hasNonNull(f)) {
        String v = node.path(f).asText("").trim();
        if (!v.isEmpty()) {
          return v;
        }
      }
    }
    return null;
  }

  private HttpResponse<String> invokeService(long tenantId, String method, String rawBody)
      throws IOException, InterruptedException {
    if (endpointUrl.isBlank() || tenantId <= 0) {
      return null;
    }
    Optional<TenantInvoiceProviderConfig> cfgOpt = configLookup.apply(tenantId);
    if (cfgOpt.isEmpty() || !cfgOpt.get().effectiveAt(clock.instant())) {
      return null;
    }
    TenantInvoiceProviderConfig cfg = cfgOpt.get();
    cfg.requireTenant(tenantId);

    String appKey = cfg.isTenantDirect() && cfg.appKey() != null && !cfg.appKey().isBlank()
        ? cfg.appKey().trim() : platformAppKey;
    String secretRef = cfg.isTenantDirect() ? cfg.credentialRef() : platformAppSecretRef;
    Optional<String> appSecretOpt = secretResolver.resolveSecret(secretRef);
    Optional<String> accessTokenOpt = secretResolver.resolveSecret(cfg.tokenRef());
    if (appKey.isBlank() || appSecretOpt.isEmpty() || accessTokenOpt.isEmpty()) {
      return null;
    }

    String senid = UUID.randomUUID().toString().replace("-", "");
    String nonce = String.valueOf(10000000 + RANDOM.nextInt(89999999));
    String timestamp = String.valueOf(clock.instant().getEpochSecond());
    String sign = NuonuoSignUtil.sign(appKey, appSecretOpt.get(), senid, nonce, timestamp, rawBody);

    String url = endpointUrl + (endpointUrl.contains("?") ? "&" : "?")
        + "senid=" + senid + "&nonce=" + nonce + "&timestamp=" + timestamp + "&appkey=" + appKey;
    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(5))
        .header("Content-Type", "application/json;charset=UTF-8")
        .header("accessToken", accessTokenOpt.get())
        .header("method", method)
        .header("userTax", cfg.salerTaxNum())
        .header("X-Nuonuo-Sign", sign)
        .POST(HttpRequest.BodyPublishers.ofString(rawBody, StandardCharsets.UTF_8))
        .build();
    return httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }
}
