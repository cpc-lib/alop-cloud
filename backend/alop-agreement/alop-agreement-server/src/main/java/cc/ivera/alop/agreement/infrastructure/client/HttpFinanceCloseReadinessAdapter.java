package cc.ivera.alop.agreement.infrastructure.client;

import cc.ivera.alop.agreement.application.service.FinanceCloseReadinessPort;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Fail-closed HTTP client querying alop-finance:
 * GET /internal/finance/v1/agreements/{agreementId}/close-readiness?tenantId={tenantId}
 */
public class HttpFinanceCloseReadinessAdapter implements FinanceCloseReadinessPort {

  private static final ErrorDefinition GATE_NOT_CONFIGURED =
      new ErrorDefinition("FINANCE_CLOSE_GATE_NOT_CONFIGURED", 503, false,
          "alop-finance close-readiness URL or internal token is not configured");
  private static final ErrorDefinition GATE_UNAVAILABLE =
      new ErrorDefinition("FINANCE_CLOSE_GATE_UNAVAILABLE", 503, true,
          "Unable to verify finance close-readiness; refusing to close agreement (fail-closed)");

  private final String financeBaseUrl;
  private final String internalAuthToken;
  private final HttpClient httpClient;

  public HttpFinanceCloseReadinessAdapter(String financeBaseUrl, String internalAuthToken) {
    this(financeBaseUrl, internalAuthToken, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
  }

  public HttpFinanceCloseReadinessAdapter(
      String financeBaseUrl, String internalAuthToken, HttpClient httpClient) {
    this.financeBaseUrl = financeBaseUrl == null ? "" : financeBaseUrl.trim().replaceAll("/+$", "");
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public CloseReadinessResult checkCloseReadiness(long tenantId, long agreementId) {
    if (financeBaseUrl.isEmpty() || internalAuthToken.isEmpty()) {
      throw new BusinessException(GATE_NOT_CONFIGURED);
    }
    URI uri = URI.create(
        financeBaseUrl + "/internal/finance/v1/agreements/" + agreementId + "/close-readiness?tenantId=" + tenantId);
    HttpRequest req = HttpRequest.newBuilder(uri)
        .timeout(Duration.ofSeconds(5))
        .header("X-Tenant-Id", Long.toString(tenantId))
        .header(InternalTokenVerifier.HEADER_NAME, internalAuthToken)
        .GET()
        .build();
    try {
      HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new BusinessException(GATE_UNAVAILABLE);
      }
      String body = resp.body() == null ? "" : resp.body();
      boolean ready = body.replaceAll("\\s+", "").contains("\"ready\":true");
      List<String> blockers = new ArrayList<>();
      if (!ready) {
        if (body.contains("OPEN_RECEIVABLES")) blockers.add("OPEN_RECEIVABLES");
        if (body.contains("OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS")) blockers.add("OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS");
        if (blockers.isEmpty()) blockers.add("FINANCE_GATE_BLOCKED");
      }
      return new CloseReadinessResult(ready, blockers);
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new BusinessException(GATE_UNAVAILABLE);
    }
  }
}
