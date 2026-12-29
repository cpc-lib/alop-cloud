package cc.ivera.alop.ap.infrastructure.integration;

import cc.ivera.alop.ap.application.service.PaymentWithdrawBridgePort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

/**
 * HTTP adapter calling alop-payment internal withdraw API.
 * Fails closed with 503 when base URL or internal auth token is not configured.
 */
public class HttpPaymentWithdrawBridgeAdapter implements PaymentWithdrawBridgePort {

  private static final ErrorDefinition NOT_CONFIGURED =
      new ErrorDefinition("PAYMENT_WITHDRAW_BRIDGE_NOT_CONFIGURED", 503, false,
          "alop-payment withdraw bridge URL or internal auth token is not configured");
  private static final ErrorDefinition BRIDGE_UNAVAILABLE =
      new ErrorDefinition("PAYMENT_WITHDRAW_BRIDGE_UNAVAILABLE", 503, true,
          "Failed to create withdraw_order in alop-payment");

  private final String paymentBaseUrl;
  private final String internalAuthToken;
  private final HttpClient httpClient;

  public HttpPaymentWithdrawBridgeAdapter(String paymentBaseUrl, String internalAuthToken) {
    this(paymentBaseUrl, internalAuthToken, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
  }

  public HttpPaymentWithdrawBridgeAdapter(
      String paymentBaseUrl, String internalAuthToken, HttpClient httpClient) {
    this.paymentBaseUrl = paymentBaseUrl == null ? "" : paymentBaseUrl.trim().replaceAll("/+$", "");
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public CreateWithdrawBridgeRes createWithdrawOrder(CreateWithdrawBridgeReq req) {
    if (paymentBaseUrl.isEmpty() || internalAuthToken.isEmpty()) {
      throw new BusinessException(NOT_CONFIGURED);
    }
    String json = "{"
        + "\"tenantId\":" + req.tenantId() + ","
        + "\"applicantUserId\":" + req.applicantUserId() + ","
        + "\"cmd\":{"
        + "\"withdrawNo\":\"" + esc(req.withdrawNo()) + "\","
        + "\"sourceType\":\"" + esc(req.sourceType()) + "\","
        + "\"sourceId\":" + req.sourceId() + ","
        + "\"channel\":\"" + esc(req.channel()) + "\","
        + "\"merchantMode\":\"" + esc(req.merchantMode()) + "\","
        + "\"credentialRef\":\"" + esc(req.credentialRef()) + "\","
        + "\"amount\":" + req.amount().toPlainString() + ","
        + "\"currency\":\"" + esc(req.currency()) + "\","
        + "\"payeeName\":\"" + esc(req.payeeName()) + "\","
        + "\"payeeAccount\":\"" + esc(req.payeeAccount()) + "\","
        + "\"payeeBankName\":\"" + esc(req.payeeBankName()) + "\""
        + "}}";
    HttpRequest httpReq = HttpRequest.newBuilder(URI.create(paymentBaseUrl + "/internal/payment/v1/withdraws"))
        .timeout(Duration.ofSeconds(10))
        .header("Content-Type", "application/json")
        .header("X-Tenant-Id", Long.toString(req.tenantId()))
        .header(InternalTokenVerifier.HEADER_NAME, internalAuthToken)
        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
        .build();
    try {
      HttpResponse<String> resp = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new BusinessException(BRIDGE_UNAVAILABLE);
      }
      return new CreateWithdrawBridgeRes(req.withdrawNo(), "SUBMITTED_TO_PAYMENT", null);
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new BusinessException(BRIDGE_UNAVAILABLE);
    }
  }

  private static String esc(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
