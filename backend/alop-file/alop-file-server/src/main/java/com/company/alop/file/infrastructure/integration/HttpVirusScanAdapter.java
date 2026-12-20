package com.company.alop.file.infrastructure.integration;

import com.company.alop.file.application.service.VirusScanPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-JDK HTTP client for external virus-scan bridges (ClamAV/ICAP REST gateway).
 * Always fails closed to {@code PENDING} when unconfigured or unreachable — never fabricates {@code CLEAN}.
 */
public final class HttpVirusScanAdapter implements VirusScanPort {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @FunctionalInterface
  interface Transport {
    RawResponse postJson(URI uri, String json, Duration timeout) throws IOException, InterruptedException;
  }

  record RawResponse(int statusCode, String body) {
  }

  private final String endpoint;
  private final Duration timeout;
  private final Transport transport;

  public HttpVirusScanAdapter(String endpoint, Duration timeout) {
    this(endpoint, timeout, defaultTransport(timeout));
  }

  HttpVirusScanAdapter(String endpoint, Duration timeout, Transport transport) {
    this.endpoint = endpoint == null ? "" : endpoint.trim();
    this.timeout = timeout == null ? Duration.ofSeconds(3) : timeout;
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public boolean isConfigured() {
    if (endpoint.isBlank() || endpoint.startsWith("CHANGE_ME")) return false;
    try {
      URI u = URI.create(endpoint);
      return ("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme()))
          && u.getHost() != null && !u.getHost().isBlank();
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }

  @Override
  public ScanOutcome scanObject(String bucket, String objectKey, String sha256) {
    if (!isConfigured()) {
      return ScanOutcome.pending();
    }
    try {
      String json = MAPPER.writeValueAsString(Map.of(
          "bucket", bucket == null ? "" : bucket,
          "objectKey", objectKey == null ? "" : objectKey,
          "sha256", sha256 == null ? "" : sha256));
      RawResponse resp = transport.postJson(URI.create(endpoint), json, timeout);
      if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
        return ScanOutcome.pending();
      }
      JsonNode node = MAPPER.readTree(resp.body());
      String status = node == null ? "PENDING" : node.path("status").asText("PENDING").trim().toUpperCase();
      if ("CLEAN".equals(status) || "INFECTED".equals(status)) {
        return new ScanOutcome(status, node.path("detail").asText(""));
      }
      return ScanOutcome.pending();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return ScanOutcome.pending();
    } catch (IOException | RuntimeException ex) {
      return ScanOutcome.pending();
    }
  }

  private static Transport defaultTransport(Duration timeout) {
    Duration eff = timeout == null ? Duration.ofSeconds(3) : timeout;
    HttpClient client = HttpClient.newBuilder()
        .connectTimeout(eff)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    return (uri, json, reqTimeout) -> {
      HttpRequest req = HttpRequest.newBuilder(uri)
          .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
          .timeout(reqTimeout)
          .header("Content-Type", "application/json")
          .build();
      HttpResponse<String> r = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return new RawResponse(r.statusCode(), r.body());
    };
  }
}
