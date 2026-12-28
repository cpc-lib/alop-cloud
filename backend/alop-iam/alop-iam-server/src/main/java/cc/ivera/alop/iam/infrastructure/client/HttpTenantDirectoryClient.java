package cc.ivera.alop.iam.infrastructure.client;

import cc.ivera.alop.framework.observability.TraceHeaderPropagator;
import cc.ivera.alop.iam.application.service.TenantDirectoryClient;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryBatchQueryRequest;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryBatchQueryResponse;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Fail-closed HTTP/mTLS client for Tenant Core internal directory batch-query.
 */
public class HttpTenantDirectoryClient implements TenantDirectoryClient {

  private static final int MAX_RESPONSE_BYTES = 16 * 1024;
  private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

  private final HttpClient httpClient;
  private final URI endpointUri;
  private final Duration timeout;
  private final String internalToken;
  private final ObjectMapper objectMapper = new ObjectMapper();

  public HttpTenantDirectoryClient(HttpClient httpClient, String baseUrl, Duration timeout) {
    this(httpClient, baseUrl, timeout, null);
  }

  public HttpTenantDirectoryClient(
      HttpClient httpClient, String baseUrl, Duration timeout, String internalToken) {
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new IllegalArgumentException("alop.security.tenant.base-url is required");
    }
    String normalized = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    this.endpointUri = URI.create(normalized + "/internal/tenant/v1/directory/batch-query");
    this.timeout = Objects.requireNonNull(timeout, "timeout must not be null");
    this.internalToken = internalToken == null ? "" : internalToken.trim();
  }

  @Override
  public Map<Long, TenantDirectoryItem> batchQuery(List<Long> tenantIds) {
    if (tenantIds == null || tenantIds.isEmpty()) {
      return Map.of();
    }
    try {
      byte[] payload = objectMapper.writeValueAsBytes(new TenantDirectoryBatchQueryRequest(tenantIds));
      HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(endpointUri)
          .timeout(timeout)
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofByteArray(payload));
      if (!internalToken.isEmpty()) {
        reqBuilder.header(INTERNAL_TOKEN_HEADER, internalToken);
      }
      TraceHeaderPropagator.injectCurrentTrace(reqBuilder);
      HttpRequest request = reqBuilder.build();
      HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
      if (response.statusCode() != 200) {
        throw new IllegalStateException("Tenant directory batch-query failed with HTTP " + response.statusCode());
      }
      byte[] bodyBytes = readBounded(response.body(), MAX_RESPONSE_BYTES);
      TenantDirectoryBatchQueryResponse parsed = objectMapper.readValue(
          new String(bodyBytes, StandardCharsets.UTF_8), TenantDirectoryBatchQueryResponse.class);
      Map<Long, TenantDirectoryItem> result = new LinkedHashMap<>();
      if (parsed != null && parsed.tenants() != null) {
        for (TenantDirectoryItem item : parsed.tenants()) {
          if (item != null && item.tenantId() > 0) {
            result.put(item.tenantId(), item);
          }
        }
      }
      return Map.copyOf(result);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while querying Tenant directory", ex);
    } catch (IOException | RuntimeException ex) {
      throw new IllegalStateException("Tenant directory batch-query unavailable", ex);
    }
  }

  private static byte[] readBounded(InputStream in, int maxBytes) throws IOException {
    try (InputStream stream = in) {
      byte[] chunk = stream.readNBytes(maxBytes + 1);
      if (chunk.length > maxBytes) {
        throw new IOException("Tenant directory response exceeded " + maxBytes + " bytes");
      }
      return chunk;
    }
  }
}
