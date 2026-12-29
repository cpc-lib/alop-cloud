package cc.ivera.alop.framework.datascope;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fail-closed HTTP client resolving {@code ORG_ONLY}/{@code ORG_AND_SUB}/{@code TEAM} targets
 * from {@code alop-organization} {@code POST /internal/organization/v1/data-scope/resolve}.
 */
public final class HttpOrganizationDataScopeResolver implements DataScopeTargetResolver {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final String endpointUrl;
  private final String internalAuthToken;
  private final HttpClient client;

  public HttpOrganizationDataScopeResolver(String baseUrl, String internalAuthToken) {
    String cleanBase = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
    this.endpointUrl = cleanBase.isEmpty() ? "" : cleanBase + "/internal/organization/v1/data-scope/resolve";
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofMillis(500))
        .build();
  }

  @Override
  public ResolvedTargets resolve(DataScopeContext context) {
    if (context == null || endpointUrl.isEmpty() || internalAuthToken.isEmpty()) {
      return ResolvedTargets.empty();
    }
    if (context.scopeType() == DataScopeType.ALL || context.scopeType() == DataScopeType.SELF) {
      return ResolvedTargets.empty();
    }
    try {
      Map<String, Object> bodyMap = new LinkedHashMap<>();
      bodyMap.put("tenantId", context.tenantId());
      bodyMap.put("membershipId", context.membershipId());
      if (context.orgId() != null) {
        bodyMap.put("orgId", context.orgId());
      }
      bodyMap.put("scopeType", context.scopeType().name());
      String body = MAPPER.writeValueAsString(bodyMap);
      HttpRequest req = HttpRequest.newBuilder(URI.create(endpointUrl))
          .timeout(Duration.ofMillis(1000))
          .header("Content-Type", "application/json")
          .header("X-Tenant-Id", Long.toString(context.tenantId()))
          .header("X-Internal-Token", internalAuthToken)
          .POST(HttpRequest.BodyPublishers.ofString(body))
          .build();
      HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
      if (resp.statusCode() != 200) {
        return ResolvedTargets.empty();
      }
      JsonNode root = MAPPER.readTree(resp.body());
      return new ResolvedTargets(readLongList(root.path("allowedOrgIds")), readLongList(root.path("allowedTeamIds")));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return ResolvedTargets.empty();
    } catch (Exception ex) {
      return ResolvedTargets.empty();
    }
  }

  private static List<Long> readLongList(JsonNode node) {
    if (!node.isArray()) {
      return List.of();
    }
    List<Long> ids = new ArrayList<>(node.size());
    for (JsonNode n : node) {
      long id = n.asLong(0L);
      if (id > 0) {
        ids.add(id);
      }
    }
    return List.copyOf(ids);
  }
}
