package com.company.alop.finance.infrastructure.client;

import com.company.alop.finance.application.saga.PaymentRefundPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;

/**
 * Queries payment refund outcome over internal HTTP. 5xx/IO maps to UNKNOWN and is never
 * treated as a definitive failure, so refund reservations remain protected.
 */
public class HttpPaymentRefundClient implements PaymentRefundPort {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private final String baseUrl;
  private final HttpClient httpClient;

  public HttpPaymentRefundClient(String baseUrl) {
    this(baseUrl, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
  }

  public HttpPaymentRefundClient(String baseUrl, HttpClient httpClient) {
    this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public Outcome queryRefund(long tenantId, String refundRequestId) {
    try {
      HttpRequest request = HttpRequest.newBuilder()
          .uri(URI.create(baseUrl + "/internal/v1/payments/refunds/" + refundRequestId + "/status"))
          .timeout(Duration.ofSeconds(3))
          .header("X-Tenant-Id", Long.toString(tenantId))
          .GET()
          .build();
      HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() >= 200 && response.statusCode() < 300) {
        JsonNode root = MAPPER.readTree(response.body());
        String outcome = root.path("outcome").asText("UNKNOWN").trim().toUpperCase();
        return switch (outcome) {
          case "CONFIRMED", "SUCCEEDED", "SUCCESS" -> Outcome.CONFIRMED;
          case "FAILED", "CANCELLED", "RELEASED" -> Outcome.FAILED;
          default -> Outcome.UNKNOWN;
        };
      }
      if (response.statusCode() >= 400 && response.statusCode() < 500) {
        return Outcome.FAILED;
      }
      return Outcome.UNKNOWN;
    } catch (Exception ex) {
      return Outcome.UNKNOWN;
    }
  }
}
