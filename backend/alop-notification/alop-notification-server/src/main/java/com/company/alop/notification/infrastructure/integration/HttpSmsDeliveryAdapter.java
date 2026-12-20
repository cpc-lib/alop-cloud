package com.company.alop.notification.infrastructure.integration;

import com.company.alop.notification.application.service.SmsDeliveryPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-JDK HTTPS Bearer adapter for external SMS gateways.
 * Fails closed with {@code UNCONFIGURED} when endpoint/secret are missing or placeholders,
 * never retries blindly, and never logs recipient phone numbers or secrets.
 */
public final class HttpSmsDeliveryAdapter implements SmsDeliveryPort {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @FunctionalInterface
  interface Transport {
    RawResponse postJson(URI uri, String bearerToken, String json, Duration timeout)
        throws IOException, InterruptedException;
  }

  record RawResponse(int statusCode, String body) {
  }

  private final String endpoint;
  private final String apiSecret;
  private final Duration timeout;
  private final Transport transport;

  public HttpSmsDeliveryAdapter(String endpoint, String apiSecret, Duration timeout) {
    this(endpoint, apiSecret, timeout, defaultTransport(timeout));
  }

  HttpSmsDeliveryAdapter(String endpoint, String apiSecret, Duration timeout, Transport transport) {
    this.endpoint = endpoint == null ? "" : endpoint.trim();
    this.apiSecret = apiSecret == null ? "" : apiSecret.trim();
    this.timeout = timeout == null ? Duration.ofSeconds(2) : timeout;
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public boolean isConfigured() {
    return isReal(endpoint) && isReal(apiSecret) && isHttps(endpoint);
  }

  @Override
  public DeliveryOutcome send(SmsSendRequest request) {
    if (!isConfigured()) {
      return DeliveryOutcome.unconfigured();
    }
    if (request == null || request.phone() == null || request.phone().isBlank()
        || request.templateCode() == null || request.templateCode().isBlank()) {
      return new DeliveryOutcome("REJECTED", null, "phone and templateCode are required");
    }
    String json;
    try {
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("messageNo", request.messageNo());
      payload.put("phone", request.phone().trim());
      payload.put("templateCode", request.templateCode().trim());
      payload.put("params", request.params() == null ? Map.of() : request.params());
      json = MAPPER.writeValueAsString(payload);
    } catch (IOException ex) {
      return new DeliveryOutcome("FAILED", null, "serialization failed");
    }
    RawResponse resp;
    try {
      resp = transport.postJson(URI.create(endpoint), apiSecret, json, timeout);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return new DeliveryOutcome("UNKNOWN", null, "interrupted");
    } catch (IOException | RuntimeException ex) {
      return new DeliveryOutcome("UNKNOWN", null, "provider transport error");
    }
    if (resp == null || resp.statusCode() < 200 || resp.statusCode() >= 300) {
      return new DeliveryOutcome("UNKNOWN", null, "unexpected provider status");
    }
    try {
      JsonNode node = resp.body() == null || resp.body().isBlank() ? null : MAPPER.readTree(resp.body());
      String msgId = node != null && node.hasNonNull("messageId") ? node.path("messageId").asText(null) : null;
      return new DeliveryOutcome("ACCEPTED", msgId, "accepted by provider");
    } catch (IOException ex) {
      return new DeliveryOutcome("UNKNOWN", null, "invalid provider response");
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
    return (uri, token, json, reqTimeout) -> {
      HttpRequest req = HttpRequest.newBuilder(uri)
          .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
          .timeout(reqTimeout)
          .header("Content-Type", "application/json")
          .header("Authorization", "Bearer " + token)
          .build();
      HttpResponse<String> r = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return new RawResponse(r.statusCode(), r.body());
    };
  }
}
