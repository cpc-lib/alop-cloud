package cc.ivera.alop.operations.infrastructure.client;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.operations.api.client.OperationsClient;
import cc.ivera.alop.operations.api.dto.WorkOrderDto;
import cc.ivera.alop.operations.api.enums.WorkOrderPriority;
import cc.ivera.alop.operations.api.enums.WorkOrderStatus;
import cc.ivera.alop.operations.api.enums.WorkOrderType;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only HTTP client for the internal operations endpoints.
 *
 * <p>Failures are never disguised as "not found": only HTTP 404 yields an empty result. Rejected
 * internal credentials surface as {@code INTERNAL_AUTH_FAILED}, and transport/protocol problems as
 * {@code DEPENDENCY_UNAVAILABLE}, so a broken trust relationship cannot silently degrade a
 * business decision.
 */
public class HttpOperationsClient implements OperationsClient {

  private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";
  private static final String TENANT_HEADER = "X-Tenant-Id";
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);

  private final String baseUrl;
  private final HttpClient httpClient;
  private final String internalToken;

  public HttpOperationsClient(String baseUrl) {
    this(baseUrl, HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(), null);
  }

  public HttpOperationsClient(String baseUrl, String internalToken) {
    this(baseUrl, HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(), internalToken);
  }

  public HttpOperationsClient(String baseUrl, HttpClient httpClient) {
    this(baseUrl, httpClient, null);
  }

  public HttpOperationsClient(String baseUrl, HttpClient httpClient, String internalToken) {
    this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    this.internalToken = internalToken;
  }

  @Override
  public Optional<WorkOrderDto> findWorkOrder(long tenantId, long workOrderId) {
    JsonNode body = call(tenantId, "/internal/operations/v1/work-orders/" + workOrderId);
    if (body == null) {
      return Optional.empty();
    }
    JsonNode data = body.path("data");
    return data.isObject() ? Optional.of(toDto(data)) : Optional.empty();
  }

  @Override
  public List<WorkOrderDto> listOpenWorkOrders(long tenantId) {
    JsonNode body = call(tenantId, "/internal/operations/v1/work-orders?status=OPEN");
    if (body == null) {
      return List.of();
    }
    JsonNode data = body.path("data");
    if (data.isMissingNode() || data.isNull()) {
      return List.of();
    }
    if (!data.isArray()) {
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    }
    List<WorkOrderDto> result = new ArrayList<>();
    for (JsonNode node : data) {
      result.add(toDto(node));
    }
    return result;
  }

  /** Returns the parsed body, or {@code null} when the downstream reports 404. */
  private JsonNode call(long tenantId, String path) {
    HttpResponse<String> response;
    try {
      HttpRequest.Builder builder = HttpRequest.newBuilder()
          .uri(URI.create(baseUrl + path))
          .timeout(REQUEST_TIMEOUT)
          .header(TENANT_HEADER, Long.toString(tenantId))
          .GET();
      if (internalToken != null && !internalToken.isBlank()) {
        builder.header(INTERNAL_TOKEN_HEADER, internalToken.trim());
      }
      response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    } catch (IOException ex) {
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    }
    int status = response.statusCode();
    if (status == 404) {
      return null;
    }
    if (status == 401 || status == 403) {
      throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
    }
    if (status < 200 || status >= 300) {
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    }
    try {
      return MAPPER.readTree(response.body());
    } catch (JsonProcessingException ex) {
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    }
  }

  private static WorkOrderDto toDto(JsonNode n) {
    return new WorkOrderDto(
        n.path("id").asLong(),
        n.path("tenantId").asLong(),
        n.path("workOrderNo").asText(null),
        WorkOrderType.valueOf(n.path("workOrderType").asText("OTHER")),
        n.hasNonNull("resourceUnitId") ? n.path("resourceUnitId").asLong() : null,
        n.hasNonNull("customerId") ? n.path("customerId").asLong() : null,
        n.hasNonNull("agreementId") ? n.path("agreementId").asLong() : null,
        n.hasNonNull("externalTicketId") ? n.path("externalTicketId").asText() : null,
        WorkOrderPriority.valueOf(n.path("priority").asText("MEDIUM")),
        WorkOrderStatus.valueOf(n.path("status").asText("OPEN")),
        n.hasNonNull("assigneeId") ? n.path("assigneeId").asLong() : null,
        n.hasNonNull("slaDueAt") ? Instant.parse(n.path("slaDueAt").asText()) : null,
        n.path("description").asText(null),
        n.path("version").asInt(0),
        n.hasNonNull("createdAt") ? Instant.parse(n.path("createdAt").asText()) : null,
        n.hasNonNull("updatedAt") ? Instant.parse(n.path("updatedAt").asText()) : null);
  }
}
