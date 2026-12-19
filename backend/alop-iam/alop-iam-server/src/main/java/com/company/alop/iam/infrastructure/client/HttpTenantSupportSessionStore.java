package com.company.alop.iam.infrastructure.client;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.iam.application.service.SupportSessionStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Fail-closed mTLS + token-authenticated client for {@code alop-tenant} support-session persistence. */
public class HttpTenantSupportSessionStore implements SupportSessionStore {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final ErrorDefinition TENANT_SUPPORT_UNAVAILABLE =
      new ErrorDefinition("TENANT_UNAVAILABLE", 503, true, "Tenant support session store unavailable");

  private final HttpClient httpClient;
  private final String baseUrl;
  private final String internalAuthToken;
  private final Duration timeout;

  public HttpTenantSupportSessionStore(
      HttpClient httpClient, String baseUrl, String internalAuthToken, Duration timeout) {
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    String clean = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
    if (clean.isEmpty()) {
      throw new IllegalArgumentException("alop.security.tenant.base-url is required");
    }
    this.baseUrl = clean;
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.timeout = Objects.requireNonNull(timeout, "timeout must not be null");
  }

  @Override
  public StoredSupportSession create(
      long staffUserId, long tenantId, String reason, String scope, Instant expiresAt) {
    if (internalAuthToken.isEmpty()) {
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    }
    try {
      String permissionsJson = (scope == null || scope.isBlank())
          ? "[]"
          : MAPPER.writeValueAsString(new String[] {scope.trim()});
      Map<String, Object> bodyMap = new LinkedHashMap<>();
      bodyMap.put("platformUserId", staffUserId);
      bodyMap.put("tenantId", tenantId);
      bodyMap.put("reason", reason);
      bodyMap.put("permissionsJson", permissionsJson);
      bodyMap.put("expireTime", expiresAt.toString());
      HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/internal/tenant/v1/support-sessions"))
          .timeout(timeout)
          .header("Content-Type", "application/json")
          .header("X-Internal-Token", internalAuthToken)
          .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(bodyMap)))
          .build();
      HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
      if (resp.statusCode() != 200) {
        throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
      }
      JsonNode root = MAPPER.readTree(resp.body());
      return new StoredSupportSession(
          root.path("sessionId").asText(),
          root.path("tenantId").asLong(),
          root.path("platformUserId").asLong(),
          root.path("status").asText("ACTIVE"),
          root.path("reason").asText(reason),
          scope,
          Instant.parse(root.path("expireTime").asText(expiresAt.toString())),
          Instant.parse(root.path("createdAt").asText(Instant.now().toString())));
    } catch (BusinessException ex) {
      throw ex;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    } catch (Exception ex) {
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    }
  }

  @Override
  public boolean revoke(String sessionId) {
    if (internalAuthToken.isEmpty() || sessionId == null || sessionId.isBlank()) {
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    }
    try {
      HttpRequest req = HttpRequest.newBuilder(
              URI.create(baseUrl + "/internal/tenant/v1/support-sessions/" + sessionId.trim() + "/revoke"))
          .timeout(timeout)
          .header("X-Internal-Token", internalAuthToken)
          .POST(HttpRequest.BodyPublishers.noBody())
          .build();
      HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
      if (resp.statusCode() == 200) {
        return true;
      }
      if (resp.statusCode() == 404 || resp.statusCode() == 409) {
        return false;
      }
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    } catch (BusinessException ex) {
      throw ex;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    } catch (Exception ex) {
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    }
  }
}
