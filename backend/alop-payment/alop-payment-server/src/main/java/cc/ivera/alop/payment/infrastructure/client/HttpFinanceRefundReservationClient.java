package cc.ivera.alop.payment.infrastructure.client;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.payment.application.saga.FinanceRefundReservationPort;
import cc.ivera.alop.payment.domain.model.Money;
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

  private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

  private final HttpClient httpClient;
  private final String baseUrl;
  private final String internalToken;

  public HttpFinanceRefundReservationClient(String baseUrl) {
    this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(), baseUrl, null);
  }

  public HttpFinanceRefundReservationClient(String baseUrl, String internalToken) {
    this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(), baseUrl, internalToken);
  }

  public HttpFinanceRefundReservationClient(HttpClient httpClient, String baseUrl) {
    this(httpClient, baseUrl, null);
  }

  public HttpFinanceRefundReservationClient(
      HttpClient httpClient, String baseUrl, String internalToken) {
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new IllegalArgumentException("baseUrl is required");
    }
    this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    this.internalToken = internalToken == null ? "" : internalToken.trim();
  }

  @Override
  public String reserveRefundAmount(long tenantId, long paymentOrderId, Money refundAmount, String refundRequestId) {
    String body = "{\"tenantId\":" + tenantId
        + ",\"paymentOrderId\":" + paymentOrderId
        + ",\"amount\":\"" + refundAmount.amount().toPlainString()
        + "\",\"currency\":\"" + refundAmount.currency()
        + "\",\"refundRequestId\":\"" + escape(refundRequestId) + "\"}";
    String response = post(tenantId, "/internal/v1/finance/refund-reservations", body);
    return response == null || response.isBlank() ? refundRequestId : response.trim();
  }

  @Override
  public void confirmRefundReservation(long tenantId, String reservationId, String refundNo) {
    String body = "{\"tenantId\":" + tenantId
        + ",\"reservationId\":\"" + escape(reservationId)
        + "\",\"refundNo\":\"" + escape(refundNo) + "\"}";
    post(tenantId, "/internal/v1/finance/refund-reservations/confirm", body);
  }

  @Override
  public void releaseRefundReservation(long tenantId, String reservationId, String reason) {
    String body = "{\"tenantId\":" + tenantId
        + ",\"reservationId\":\"" + escape(reservationId)
        + "\",\"reason\":\"" + escape(reason) + "\"}";
    post(tenantId, "/internal/v1/finance/refund-reservations/release", body);
  }

  private String post(long tenantId, String path, String jsonBody) {
    try {
      HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
          .timeout(Duration.ofSeconds(5))
          .header("Content-Type", "application/json")
          .header("X-Tenant-Id", Long.toString(tenantId));
      if (!internalToken.isEmpty()) {
        builder.header(INTERNAL_TOKEN_HEADER, internalToken);
      }
      HttpRequest request = builder
          .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
          .build();
      HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() == 401 || response.statusCode() == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        throw new IllegalStateException("Finance refund reservation call failed with HTTP " + response.statusCode());
      }
      return response.body();
    } catch (BusinessException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new IllegalStateException("Finance refund reservation call failed: " + path, ex);
    }
  }

  private static String escape(String value) {
    return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
