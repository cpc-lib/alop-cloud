package com.company.alop.payment.infrastructure.integration;

import com.company.alop.payment.application.service.PaymentProviderQueryPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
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
 * Pure-JDK HTTPS HMAC-SHA256 status-query adapter for {@link PaymentProviderQueryPort}.
 * Never retries blindly and never fabricates {@code SUCCEEDED}; returns {@code UNKNOWN} whenever
 * credentials are unconfigured/placeholders, transport fails, or upstream state is ambiguous.
 */
public final class HttpPaymentProviderQueryAdapter implements PaymentProviderQueryPort {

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

  public HttpPaymentProviderQueryAdapter(String baseUrl, String hmacSecret, Duration timeout) {
    this(baseUrl, hmacSecret, timeout, defaultTransport(timeout));
  }

  HttpPaymentProviderQueryAdapter(String baseUrl, String hmacSecret, Duration timeout, Transport transport) {
    this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
    this.hmacSecret = hmacSecret == null ? "" : hmacSecret.trim();
    this.timeout = timeout == null ? Duration.ofSeconds(2) : timeout;
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public boolean isConfigured() {
    return isReal(baseUrl) && isReal(hmacSecret) && isHttps(baseUrl);
  }

  @Override
  public QueryResult queryPayment(long tenantId, String channel, String paymentNo) {
    return executeQuery("/payments/query", tenantId, channel, paymentNo, "paymentNo");
  }

  @Override
  public QueryResult queryRefund(long tenantId, String channel, String refundNo) {
    return executeQuery("/refunds/query", tenantId, channel, refundNo, "refundNo");
  }

  private QueryResult executeQuery(String path, long tenantId, String channel, String orderNo, String paramName) {
    if (!isConfigured() || tenantId <= 0 || orderNo == null || orderNo.isBlank()) {
      return QueryResult.unknown();
    }
    String normalizedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    String query = "tenantId=" + tenantId
        + "&channel=" + enc(channel == null ? "" : channel.trim().toUpperCase())
        + "&" + paramName + "=" + enc(orderNo.trim());
    String sig;
    try {
      sig = hmacSha256Hex(hmacSecret, path + "?" + query);
    } catch (GeneralSecurityException ex) {
      return QueryResult.unknown();
    }
    RawResponse resp;
    try {
      resp = transport.get(URI.create(normalizedBase + path + "?" + query), sig, timeout);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return QueryResult.unknown();
    } catch (IOException | RuntimeException ex) {
      return QueryResult.unknown();
    }
    if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
      return QueryResult.unknown();
    }
    try {
      JsonNode node = MAPPER.readTree(resp.body());
      if (node == null) return QueryResult.unknown();
      String outcome = node.path("outcome").asText("UNKNOWN").trim().toUpperCase();
      if (!"SUCCEEDED".equals(outcome) && !"FAILED".equals(outcome) && !"CLOSED".equals(outcome)) {
        return QueryResult.unknown();
      }
      String tradeNo = node.hasNonNull("providerTradeNo") ? node.path("providerTradeNo").asText(null) : null;
      BigDecimal amount = node.hasNonNull("amount") ? new BigDecimal(node.path("amount").asText()) : null;
      String currency = node.hasNonNull("currency") ? node.path("currency").asText(null) : null;
      if ("SUCCEEDED".equals(outcome) && (tradeNo == null || tradeNo.isBlank() || amount == null || currency == null)) {
        return QueryResult.unknown();
      }
      return new QueryResult(outcome, tradeNo, amount, currency);
    } catch (IOException | NumberFormatException ex) {
      return QueryResult.unknown();
    }
  }

  static String hmacSha256Hex(String secret, String message) throws GeneralSecurityException {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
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

  private static String enc(String val) {
    return URLEncoder.encode(val, StandardCharsets.UTF_8);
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
