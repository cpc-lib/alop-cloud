package com.company.alop.invoice.infrastructure.integration;

import com.company.alop.invoice.application.service.InvoiceProviderQueryPort;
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
import java.time.Duration;
import java.util.Objects;

/**
 * Pure-JDK HTTPS API-key adapter for external tax/e-invoice status reconciliation.
 * Never retries blindly and never fabricates {@code ISSUED}/{@code SUCCEEDED}; returns {@code UNKNOWN}
 * when unconfigured/placeholders, transport fails, or upstream response is ambiguous.
 */
public final class HttpInvoiceProviderQueryAdapter implements InvoiceProviderQueryPort {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @FunctionalInterface
  interface Transport {
    RawResponse get(URI uri, String apiKey, Duration timeout) throws IOException, InterruptedException;
  }

  record RawResponse(int statusCode, String body) {
  }

  private final String baseUrl;
  private final String apiKey;
  private final Duration timeout;
  private final Transport transport;

  public HttpInvoiceProviderQueryAdapter(String baseUrl, String apiKey, Duration timeout) {
    this(baseUrl, apiKey, timeout, defaultTransport(timeout));
  }

  HttpInvoiceProviderQueryAdapter(String baseUrl, String apiKey, Duration timeout, Transport transport) {
    this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
    this.apiKey = apiKey == null ? "" : apiKey.trim();
    this.timeout = timeout == null ? Duration.ofSeconds(2) : timeout;
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public boolean isConfigured() {
    return isReal(baseUrl) && isReal(apiKey) && isHttps(baseUrl);
  }

  @Override
  public InvoiceQueryOutcome queryInvoiceIssue(long tenantId, String providerRequestNo) {
    return executeQuery("/invoices/query", tenantId, providerRequestNo, true);
  }

  @Override
  public InvoiceQueryOutcome queryRedFlush(long tenantId, String providerRequestNo) {
    return executeQuery("/red-flushes/query", tenantId, providerRequestNo, false);
  }

  private InvoiceQueryOutcome executeQuery(String path, long tenantId, String reqNo, boolean requireInvoiceNo) {
    if (!isConfigured() || tenantId <= 0 || reqNo == null || reqNo.isBlank()) {
      return InvoiceQueryOutcome.unknown();
    }
    String normalizedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    String url = normalizedBase + path + "?tenantId=" + tenantId + "&requestNo=" + enc(reqNo.trim());
    RawResponse resp;
    try {
      resp = transport.get(URI.create(url), apiKey, timeout);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return InvoiceQueryOutcome.unknown();
    } catch (IOException | RuntimeException ex) {
      return InvoiceQueryOutcome.unknown();
    }
    if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
      return InvoiceQueryOutcome.unknown();
    }
    try {
      JsonNode node = MAPPER.readTree(resp.body());
      if (node == null) return InvoiceQueryOutcome.unknown();
      String status = node.path("status").asText("UNKNOWN").trim().toUpperCase();
      if (!"ISSUED".equals(status) && !"SUCCEEDED".equals(status)
          && !"FAILED".equals(status) && !"REJECTED".equals(status)) {
        return InvoiceQueryOutcome.unknown();
      }
      String invoiceNo = node.hasNonNull("invoiceNo") ? node.path("invoiceNo").asText(null) : null;
      if (requireInvoiceNo && "ISSUED".equals(status) && (invoiceNo == null || invoiceNo.isBlank())) {
        return InvoiceQueryOutcome.unknown();
      }
      String provider = node.hasNonNull("provider") ? node.path("provider").asText(null) : null;
      String providerInvoiceId = node.hasNonNull("providerInvoiceId") ? node.path("providerInvoiceId").asText(null) : null;
      BigDecimal amount = node.hasNonNull("amount") ? new BigDecimal(node.path("amount").asText()) : null;
      BigDecimal taxAmount = node.hasNonNull("taxAmount") ? new BigDecimal(node.path("taxAmount").asText()) : null;
      return new InvoiceQueryOutcome(status, invoiceNo, provider, providerInvoiceId, amount, taxAmount);
    } catch (IOException | NumberFormatException ex) {
      return InvoiceQueryOutcome.unknown();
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

  private static String enc(String val) {
    return URLEncoder.encode(val, StandardCharsets.UTF_8);
  }

  private static Transport defaultTransport(Duration timeout) {
    Duration eff = timeout == null ? Duration.ofSeconds(2) : timeout;
    HttpClient client = HttpClient.newBuilder()
        .connectTimeout(eff)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    return (uri, key, reqTimeout) -> {
      HttpRequest req = HttpRequest.newBuilder(uri)
          .GET()
          .timeout(reqTimeout)
          .header("Accept", "application/json")
          .header("X-API-Key", key)
          .build();
      HttpResponse<String> r = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return new RawResponse(r.statusCode(), r.body());
    };
  }
}
