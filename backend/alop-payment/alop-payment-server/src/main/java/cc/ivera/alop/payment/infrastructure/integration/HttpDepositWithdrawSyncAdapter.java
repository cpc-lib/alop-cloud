package cc.ivera.alop.payment.infrastructure.integration;

import cc.ivera.alop.framework.security.InternalTokenVerifier;
import cc.ivera.alop.payment.application.service.DepositWithdrawSyncPort;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Best-effort HTTP adapter pushing {@code DEPOSIT_REFUND} withdraw outcomes back to
 * {@code alop-finance} {@code POST /internal/v1/security-deposits/withdraw-status}.
 * Never rolls back a completed external payout result if finance is momentarily unavailable.
 */
public class HttpDepositWithdrawSyncAdapter implements DepositWithdrawSyncPort {

  private static final Logger log = LoggerFactory.getLogger(HttpDepositWithdrawSyncAdapter.class);

  private final String financeBaseUrl;
  private final String internalAuthToken;
  private final HttpClient httpClient;

  public HttpDepositWithdrawSyncAdapter(String financeBaseUrl, String internalAuthToken) {
    this(
        financeBaseUrl,
        internalAuthToken,
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
  }

  public HttpDepositWithdrawSyncAdapter(
      String financeBaseUrl, String internalAuthToken, HttpClient httpClient) {
    this.financeBaseUrl = financeBaseUrl == null ? "" : financeBaseUrl.trim().replaceAll("/+$", "");
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public void syncDepositWithdrawStatus(WithdrawStatusSyncReq req) {
    if (financeBaseUrl.isEmpty() || internalAuthToken.isEmpty()) {
      log.debug("Skipping deposit withdraw callback for {} (finance URL or token not configured)", req.withdrawNo());
      return;
    }
    String json = "{"
        + "\"tenantId\":" + req.tenantId() + ","
        + "\"withdrawId\":" + req.withdrawId() + ","
        + "\"withdrawNo\":\"" + esc(req.withdrawNo()) + "\","
        + "\"depositAccountId\":" + req.depositAccountId() + ","
        + "\"status\":\"" + esc(req.status()) + "\","
        + "\"amount\":" + req.amount().toPlainString() + ","
        + "\"currency\":\"" + esc(req.currency()) + "\","
        + "\"providerBillNo\":" + nullableJsonStr(req.providerBillNo()) + ","
        + "\"failReason\":" + nullableJsonStr(req.failReason()) + ","
        + "\"reviewerId\":" + (req.reviewerId() == null ? "null" : req.reviewerId())
        + "}";
    HttpRequest httpReq = HttpRequest.newBuilder(
            URI.create(financeBaseUrl + "/internal/v1/security-deposits/withdraw-status"))
        .timeout(Duration.ofSeconds(8))
        .header("Content-Type", "application/json")
        .header("X-Tenant-Id", Long.toString(req.tenantId()))
        .header(InternalTokenVerifier.HEADER_NAME, internalAuthToken)
        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
        .build();
    try {
      HttpResponse<String> resp = httpClient.send(
          httpReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        log.warn("Finance withdraw-status callback for {} returned HTTP {}: {}",
            req.withdrawNo(), resp.statusCode(), resp.body());
      }
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      log.warn("Finance withdraw-status callback failed for {}: {}", req.withdrawNo(), ex.getMessage());
    }
  }

  private static String nullableJsonStr(String s) {
    return s == null ? "null" : "\"" + esc(s) + "\"";
  }

  private static String esc(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
