package com.company.alop.payment.infrastructure.client;

import com.company.alop.payment.application.saga.FinanceRefundReservationPort;
import com.company.alop.payment.domain.model.Money;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;

/**
 * JDK {@link HttpClient}-backed adapter for Finance internal refund reservation endpoints.
 */
public final class HttpFinanceRefundReservationClient implements FinanceRefundReservationPort {

  private final HttpClient httpClient;
  private final String baseUrl;

  public HttpFinanceRefundReservationClient(String baseUrl) {
    this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(), baseUrl);
  }

  public HttpFinanceRefundReservationClient(HttpClient httpClient, String baseUrl) {
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new IllegalArgumentException("baseUrl is required");
    }
    this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
  }

  @Override
  public String reserveRefundAmount(long tenantId, long paymentOrderId, Money refundAmount, String refundRequestId) {
    String body = "{\"tenantId\":" + tenantId
        + ",\"paymentOrderId\":" + paymentOrderId
        + ",\"amount\":\"" + refundAmount.amount().toPlainString()
        + "\",\"currency\":\"" + refundAmount.currency()
        + "\",\"refundRequestId\":\"" + escape(refundRequestId) + "\"}";
    String response = post("/internal/v1/finance/refund-reservations", body);
    return response == null || response.isBlank() ? refundRequestId : response.trim();
  }

  @Override
  public void confirmRefundReservation(long tenantId, String reservationId, String refundNo) {
    String body = "{\"tenantId\":" + tenantId
        + ",\"reservationId\":\"" + escape(reservationId)
        + "\",\"refundNo\":\"" + escape(refundNo) + "\"}";
    post("/internal/v1/finance/refund-reservations/confirm", body);
  }

  @Override
  public void releaseRefundReservation(long tenantId, String reservationId, String reason) {
    String body = "{\"tenantId\":" + tenantId
        + ",\"reservationId\":\"" + escape(reservationId)
        + "\",\"reason\":\"" + escape(reason) + "\"}";
    post("/internal/v1/finance/refund-reservations/release", body);
  }

  private String post(String path, String jsonBody) {
    try {
      HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
          .timeout(Duration.ofSeconds(5))
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
          .build();
      HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        throw new IllegalStateException("Finance refund reservation call failed with HTTP " + response.statusCode());
      }
      return response.body();
    } catch (Exception ex) {
      throw new IllegalStateException("Finance refund reservation call failed: " + path, ex);
    }
  }

  private static String escape(String value) {
    return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
