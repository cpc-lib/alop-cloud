package com.company.alop.ap.infrastructure.integration;

import com.company.alop.ap.application.service.ApPayoutQueryPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-JDK HTTPS HMAC-SHA256 adapter for querying AP payout status from a bank/treasury gateway.
 * Always fails closed to {@code UNKNOWN} when unconfigured/placeholders, transport fails, or status is ambiguous.
 */
public final class HttpApPayoutQueryAdapter implements ApPayoutQueryPort {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @FunctionalInterface
  interface Transport {
    RawResponse get(URI uri, String signatureHex, Duration timeout) throws IOException, InterruptedException;
  }

  record RawResponse(int statusCode, String body) {
  }

  private final String baseUrl;
  private final String hmacSecret;
  private final Duration timeout;
  private final Transport transport;

  public HttpApPayoutQueryAdapter(String baseUrl, String hmacSecret, Duration timeout) {
    this(baseUrl, hmacSecret, timeout, defaultTransport(timeout));
  }

  HttpApPayoutQueryAdapter(String baseUrl, String hmacSecret, Duration timeout, Transport transport) {
    this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
    this.hmacSecret = hmacSecret == null ? "" : hmacSecret.trim();
    this.timeout = timeout == null ? Duration.ofSeconds(2) : timeout;
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public boolean isConfigured() {
    return isReal(baseUrl) && isReal(hmacSecret) && isHttps(baseUrl);
  }

  @Override
  public PayoutQueryOutcome queryPayout(long tenantId, String requestNo) {
    if (!isConfigured() || tenantId <= 0 || requestNo == null || requestNo.isBlank()) {
      return PayoutQueryOutcome.unknown();
    }
    String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    String query = "tenantId=" + tenantId + "&requestNo=" + URLEncoder.encode(requestNo.trim(), StandardCharsets.UTF_8);
    String pathAndQuery = "/payouts/query?" + query;
    String sig;
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(hmacSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      sig = HexFormat.of().formatHex(mac.doFinal(pathAndQuery.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException ex) {
      return PayoutQueryOutcome.unknown();
    }
    try {
      RawResponse resp = transport.get(URI.create(base + pathAndQuery), sig, timeout);
      if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
        return PayoutQueryOutcome.unknown();
      }
      JsonNode node = MAPPER.readTree(resp.body());
      String status = node == null ? "UNKNOWN" : node.path("status").asText("UNKNOWN").trim().toUpperCase();
      if (!"EXECUTED".equals(status) && !"SUCCEEDED".equals(status)
          && !"FAILED".equals(status) && !"REJECTED".equals(status)) {
        return PayoutQueryOutcome.unknown();
      }
      String bankRef = node.hasNonNull("bankRef") ? node.path("bankRef").asText(null) : null;
      return new PayoutQueryOutcome(status, bankRef);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return PayoutQueryOutcome.unknown();
    } catch (IOException | RuntimeException ex) {
      return PayoutQueryOutcome.unknown();
    }
  }

  private static boolean isReal(String val) {
    return val != null && !val.isBlank() && !val.startsWith("CHANGE_ME");
  }

  private static boolean isHttps(String raw) {
    try {
      URI u = URI.create(raw);
      return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && !u.getHost().isBlank();
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }

  private static Transport defaultTransport(Duration timeout) {
    Duration eff = timeout == null ? Duration.ofSeconds(2) : timeout;
    HttpClient client = HttpClient.newBuilder()
        .connectTimeout(eff)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    return (uri, sig, reqTimeout) -> {
      HttpRequest req = HttpRequest.newBuilder(uri)
          .GET()
          .timeout(reqTimeout)
          .header("Accept", "application/json")
          .header("X-Query-Signature", sig)
          .build();
      HttpResponse<String> r = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return new RawResponse(r.statusCode(), r.body());
    };
  }
}
