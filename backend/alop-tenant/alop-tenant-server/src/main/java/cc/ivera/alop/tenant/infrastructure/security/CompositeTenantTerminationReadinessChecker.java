package cc.ivera.alop.tenant.infrastructure.security;

import cc.ivera.alop.tenant.application.port.TenantTerminationReadinessPort;
import cc.ivera.alop.tenant.domain.tenant.TenantTerminationReadiness;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Cross-service fail-closed {@link TenantTerminationReadinessPort} aggregator.
 * Calls each configured downstream readiness endpoint with {@code X-Internal-Token},
 * zero retries, and bounded timeouts; returns {@code ready()} only when at least one
 * probe is configured and every probe explicitly responds HTTP 200 with {@code {"ready":true}}.
 */
public final class CompositeTenantTerminationReadinessChecker implements TenantTerminationReadinessPort {

  public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final List<String> readinessUrls;
  private final String internalAuthToken;
  private final HttpClient httpClient;
  private final Duration requestTimeout;

  public CompositeTenantTerminationReadinessChecker(
      List<String> readinessUrls,
      String internalAuthToken,
      Duration connectTimeout,
      Duration requestTimeout) {
    this.readinessUrls = readinessUrls == null ? List.of() : readinessUrls.stream()
        .filter(Objects::nonNull)
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .toList();
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.requestTimeout = requestTimeout == null ? Duration.ofSeconds(2) : requestTimeout;
    this.httpClient = HttpClient.newBuilder()
        .connectTimeout(connectTimeout == null ? Duration.ofSeconds(1) : connectTimeout)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }

  @Override
  public TenantTerminationReadiness check(long tenantId) {
    if (tenantId <= 0 || readinessUrls.isEmpty() || internalAuthToken.isEmpty()) {
      return TenantTerminationReadiness.blocked();
    }
    for (String baseUrl : readinessUrls) {
      String sep = baseUrl.contains("?") ? "&" : "?";
      URI uri;
      try {
        uri = URI.create(baseUrl + sep + "tenantId=" + tenantId);
      } catch (IllegalArgumentException ex) {
        return TenantTerminationReadiness.blocked();
      }
      HttpRequest request = HttpRequest.newBuilder(uri)
          .timeout(requestTimeout)
          .header("X-Tenant-Id", Long.toString(tenantId))
          .header(INTERNAL_TOKEN_HEADER, internalAuthToken)
          .header("Accept", "application/json")
          .GET()
          .build();
      try {
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200 || response.body() == null) {
          return TenantTerminationReadiness.blocked();
        }
        JsonNode root = MAPPER.readTree(response.body());
        JsonNode readyNode = root.has("data") ? root.path("data").path("ready") : root.path("ready");
        if (!readyNode.isBoolean() || !readyNode.booleanValue()) {
          return TenantTerminationReadiness.blocked();
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return TenantTerminationReadiness.blocked();
      } catch (Exception ex) {
        return TenantTerminationReadiness.blocked();
      }
    }
    return TenantTerminationReadiness.ready();
  }
}
