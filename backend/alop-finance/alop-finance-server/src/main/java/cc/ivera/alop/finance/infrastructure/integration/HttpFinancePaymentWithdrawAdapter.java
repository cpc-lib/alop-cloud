package cc.ivera.alop.finance.infrastructure.integration;

import cc.ivera.alop.finance.application.service.FinancePaymentWithdrawPort;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTTP adapter calling {@code alop-payment} {@code POST /internal/payment/v1/withdraws}.
 * Fails closed with 503 when base URL or internal auth token is missing.
 */
public class HttpFinancePaymentWithdrawAdapter implements FinancePaymentWithdrawPort {

  public static final ErrorDefinition NOT_CONFIGURED =
      new ErrorDefinition("PAYMENT_WITHDRAW_BRIDGE_NOT_CONFIGURED", 503, false,
          "alop-payment withdraw bridge URL or internal auth token is not configured");
  public static final ErrorDefinition BRIDGE_UNAVAILABLE =
      new ErrorDefinition("PAYMENT_WITHDRAW_BRIDGE_UNAVAILABLE", 503, true,
          "Failed to create DEPOSIT_REFUND withdraw_order in alop-payment");

  private static final Pattern STATUS_PATTERN = Pattern.compile("\"status\"\\s*:\\s*\"([^\"]+)\"");
  private static final Pattern BILL_NO_PATTERN = Pattern.compile("\"providerBillNo\"\\s*:\\s*\"([^\"]+)\"");

  private final String paymentBaseUrl;
  private final String internalAuthToken;
  private final HttpClient httpClient;

  public HttpFinancePaymentWithdrawAdapter(String paymentBaseUrl, String internalAuthToken) {
    this(
        paymentBaseUrl,
        internalAuthToken,
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
  }

  public HttpFinancePaymentWithdrawAdapter(
      String paymentBaseUrl, String internalAuthToken, HttpClient httpClient) {
    this.paymentBaseUrl = paymentBaseUrl == null ? "" : paymentBaseUrl.trim().replaceAll("/+$", "");
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public CreateDepositWithdrawRes createWithdrawOrder(CreateDepositWithdrawReq req) {
    if (paymentBaseUrl.isEmpty() || internalAuthToken.isEmpty()) {
      throw new BusinessException(NOT_CONFIGURED);
    }
    String json = "{"
        + "\"tenantId\":" + req.tenantId() + ","
        + "\"applicantUserId\":" + req.applicantUserId() + ","
        + "\"cmd\":{"
        + "\"withdrawNo\":\"" + esc(req.withdrawNo()) + "\","
        + "\"sourceType\":\"DEPOSIT_REFUND\","
        + "\"sourceId\":" + req.sourceId() + ","
        + "\"channel\":\"" + esc(req.channel()) + "\","
        + "\"merchantMode\":\"" + esc(req.merchantMode()) + "\","
        + "\"credentialRef\":\"" + esc(req.credentialRef()) + "\","
        + "\"amount\":" + req.amount().toPlainString() + ","
        + "\"currency\":\"" + esc(req.currency()) + "\","
        + "\"payeeName\":\"" + esc(req.payeeName()) + "\","
        + "\"payeeAccount\":\"" + esc(req.payeeAccount()) + "\","
        + "\"payeeBankName\":\"" + esc(req.payeeBankName()) + "\","
        + "\"originalPaymentNo\":\"" + esc(req.originalPaymentNo()) + "\""
        + "}}";
    HttpRequest httpReq = HttpRequest.newBuilder(
            URI.create(paymentBaseUrl + "/internal/payment/v1/withdraws"))
        .timeout(Duration.ofSeconds(10))
        .header("Content-Type", "application/json")
        .header("X-Tenant-Id", Long.toString(req.tenantId()))
        .header(InternalTokenVerifier.HEADER_NAME, internalAuthToken)
        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
        .build();
    try {
      HttpResponse<String> resp = httpClient.send(
          httpReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      String body = resp.body() == null ? "" : resp.body();
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new BusinessException(new ErrorDefinition(
            BRIDGE_UNAVAILABLE.code(),
            resp.statusCode() >= 400 && resp.statusCode() < 500 ? resp.statusCode() : 503,
            resp.statusCode() >= 500,
            "alop-payment returned HTTP " + resp.statusCode() + " while creating deposit withdraw"));
      }
      String status = extract(STATUS_PATTERN, body, "PENDING_REVIEW");
      String billNo = extract(BILL_NO_PATTERN, body, null);
      return new CreateDepositWithdrawRes(req.withdrawNo(), status, billNo);
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new BusinessException(BRIDGE_UNAVAILABLE);
    }
  }

  private static String extract(Pattern pattern, String body, String fallback) {
    Matcher m = pattern.matcher(body);
    return m.find() ? m.group(1) : fallback;
  }

  private static String esc(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
