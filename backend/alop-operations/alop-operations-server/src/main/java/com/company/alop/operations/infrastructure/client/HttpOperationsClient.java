package com.company.alop.operations.infrastructure.client;

import com.company.alop.operations.api.client.OperationsClient;
import com.company.alop.operations.api.dto.WorkOrderDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

/** Read-only HTTP client for the internal operations endpoints. */
public class HttpOperationsClient implements OperationsClient {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private final String baseUrl;
  private final HttpClient httpClient;

  public HttpOperationsClient(String baseUrl) {
    this(baseUrl, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
  }

  public HttpOperationsClient(String baseUrl, HttpClient httpClient) {
    this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public Optional<WorkOrderDto> findWorkOrder(long tenantId, long workOrderId) {
    try {
      HttpRequest request = HttpRequest.newBuilder()
          .uri(URI.create(baseUrl + "/internal/operations/v1/work-orders/" + workOrderId))
          .timeout(Duration.ofSeconds(3))
          .header("X-Tenant-Id", Long.toString(tenantId))
          .GET()
          .build();
      HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() == 404) {
        return Optional.empty();
      }
      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        return Optional.empty();
      }
      JsonNode data = MAPPER.readTree(response.body()).path("data");
      return data.isMissingNode() || data.isNull() || !data.isObject()
          ? Optional.empty() : Optional.of(toDto(data));
    } catch (Exception ex) {
      return Optional.empty();
    }
  }

  @Override
  public List<WorkOrderDto> listOpenWorkOrders(long tenantId) {
    try {
      HttpRequest request = HttpRequest.newBuilder()
          .uri(URI.create(baseUrl + "/internal/operations/v1/work-orders?status=OPEN"))
          .timeout(Duration.ofSeconds(3))
          .header("X-Tenant-Id", Long.toString(tenantId))
          .GET()
          .build();
      HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        return List.of();
      }
      JsonNode data = MAPPER.readTree(response.body()).path("data");
      List<WorkOrderDto> result = new ArrayList<>();
      if (data.isArray()) {
        for (JsonNode node : data) {
          result.add(toDto(node));
        }
      }
      return result;
    } catch (Exception ex) {
      return List.of();
    }
  }

  private static WorkOrderDto toDto(JsonNode n) {
    return new WorkOrderDto(
        n.path("id").asLong(),
        n.path("tenantId").asLong(),
        n.path("workOrderNo").asText(null),
        com.company.alop.operations.api.enums.WorkOrderType.valueOf(
            n.path("workOrderType").asText("OTHER")),
        n.hasNonNull("resourceUnitId") ? n.path("resourceUnitId").asLong() : null,
        n.hasNonNull("customerId") ? n.path("customerId").asLong() : null,
        n.hasNonNull("agreementId") ? n.path("agreementId").asLong() : null,
        n.hasNonNull("externalTicketId") ? n.path("externalTicketId").asText() : null,
        com.company.alop.operations.api.enums.WorkOrderPriority.valueOf(
            n.path("priority").asText("MEDIUM")),
        com.company.alop.operations.api.enums.WorkOrderStatus.valueOf(
            n.path("status").asText("OPEN")),
        n.hasNonNull("assigneeId") ? n.path("assigneeId").asLong() : null,
        n.hasNonNull("slaDueAt") ? Instant.parse(n.path("slaDueAt").asText()) : null,
        n.path("description").asText(null),
        n.path("version").asInt(0),
        n.hasNonNull("createdAt") ? Instant.parse(n.path("createdAt").asText()) : null,
        n.hasNonNull("updatedAt") ? Instant.parse(n.path("updatedAt").asText()) : null);
  }
}
