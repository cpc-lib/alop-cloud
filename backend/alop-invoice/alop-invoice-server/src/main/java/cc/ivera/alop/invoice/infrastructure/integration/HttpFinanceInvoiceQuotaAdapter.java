package cc.ivera.alop.invoice.infrastructure.integration;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import cc.ivera.alop.invoice.application.service.InvoiceQuotaReservationPort;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import java.io.IOException;
import java.math.BigDecimal;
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
 * Pure-JDK HTTP adapter calling {@code alop-finance} internal quota endpoints:
 * {@code POST /internal/v1/invoice-quota/reserve} and {@code POST /internal/v1/invoice-quota/release}.
 *
 * <p>Fail-closed when {@code financeBaseUrl} is configured: rejects over-quota / duplicate
 * allocations with {@code 409 INVOICE_QUOTA_EXCEEDED} and surfaces {@code 503} if Finance is unreachable.
 */
public class HttpFinanceInvoiceQuotaAdapter implements InvoiceQuotaReservationPort {

  private static final Logger log = LoggerFactory.getLogger(HttpFinanceInvoiceQuotaAdapter.class);

  private final String financeBaseUrl;
  private final String internalAuthToken;
  private final HttpClient httpClient;

  public HttpFinanceInvoiceQuotaAdapter(String financeBaseUrl, String internalAuthToken) {
    this(
        financeBaseUrl,
        internalAuthToken,
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build());
  }

  public HttpFinanceInvoiceQuotaAdapter(
      String financeBaseUrl, String internalAuthToken, HttpClient httpClient) {
    this.financeBaseUrl = financeBaseUrl == null ? "" : financeBaseUrl.trim().replaceAll("/+$", "");
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public void reserveQuota(long tenantId, long invoiceApplicationId, long allocationId, BigDecimal amount) {
    if (financeBaseUrl.isEmpty()) {
      return;
    }
    String json = "{"
        + "\"invoiceApplicationId\":" + invoiceApplicationId + ","
        + "\"allocationId\":" + allocationId + ","
        + "\"amount\":" + amount.toPlainString()
        + "}";
    HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(
            URI.create(financeBaseUrl + "/internal/v1/invoice-quota/reserve"))
        .timeout(Duration.ofSeconds(6))
        .header("Content-Type", "application/json")
        .header("X-Tenant-Id", Long.toString(tenantId))
        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
    if (!internalAuthToken.isEmpty()) {
      reqBuilder.header(InternalTokenVerifier.HEADER_NAME, internalAuthToken);
    }
    HttpResponse<String> resp;
    try {
      resp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException(InvoiceService.INVOICE_QUOTA_UNAVAILABLE);
    } catch (IOException ex) {
      log.warn("Finance quota reserve call failed for app={} alloc={}: {}",
          invoiceApplicationId, allocationId, ex.getMessage());
      throw new BusinessException(InvoiceService.INVOICE_QUOTA_UNAVAILABLE);
    }
    int code = resp.statusCode();
    if (code >= 200 && code < 300) {
      return;
    }
    if (code == 409) {
      throw new BusinessException(InvoiceService.INVOICE_QUOTA_EXCEEDED);
    }
    if (code == 404) {
      throw new BusinessException(InvoiceService.INVOICE_ALLOCATION_NOT_FOUND);
    }
    log.warn("Finance quota reserve returned HTTP {} for app={} alloc={}: {}",
        code, invoiceApplicationId, allocationId, resp.body());
    throw new BusinessException(InvoiceService.INVOICE_QUOTA_UNAVAILABLE);
  }

  @Override
  public void releaseQuotaBestEffort(long tenantId, long invoiceApplicationId) {
    if (financeBaseUrl.isEmpty()) {
      return;
    }
    String json = "{\"invoiceApplicationId\":" + invoiceApplicationId + "}";
    HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(
            URI.create(financeBaseUrl + "/internal/v1/invoice-quota/release"))
        .timeout(Duration.ofSeconds(5))
        .header("Content-Type", "application/json")
        .header("X-Tenant-Id", Long.toString(tenantId))
        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
    if (!internalAuthToken.isEmpty()) {
      reqBuilder.header(InternalTokenVerifier.HEADER_NAME, internalAuthToken);
    }
    try {
      httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    } catch (IOException ex) {
      log.warn("Compensating finance quota release failed for app={}: {}", invoiceApplicationId, ex.getMessage());
    }
  }
}
