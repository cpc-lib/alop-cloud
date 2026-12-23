package com.company.alop.crm.infrastructure.client;

import com.company.alop.crm.api.client.CrmClient;
import com.company.alop.crm.api.dto.Customer360Dto;
import com.company.alop.crm.api.dto.CustomerDto;
import com.company.alop.crm.api.enums.CustomerStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Read-only HTTP client for internal CRM endpoints. */
public class HttpCrmClient implements CrmClient {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private final String baseUrl;
  private final HttpClient httpClient;

  public HttpCrmClient(String baseUrl) {
    this(baseUrl, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
  }

  public HttpCrmClient(String baseUrl, HttpClient httpClient) {
    this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public Optional<CustomerDto> findCustomer(long tenantId, long customerId) {
    JsonNode data = get(tenantId, "/internal/crm/v1/customers/" + customerId);
    return data == null || !data.isObject() ? Optional.empty() : Optional.of(toCustomer(data));
  }

  @Override
  public Customer360Dto getCustomer360(long tenantId, long customerId) {
    JsonNode data = get(tenantId, "/internal/crm/v1/customers/" + customerId + "/360");
    if (data == null || !data.isObject()) {
      return new Customer360Dto(tenantId, customerId, null, List.of(), List.of(), List.of());
    }
    CustomerDto customer = data.hasNonNull("customer") ? toCustomer(data.path("customer")) : null;
    return new Customer360Dto(tenantId, customerId, customer,
        data.path("opportunities").isArray() ? List.of() : List.of(),
        data.path("viewings").isArray() ? List.of() : List.of(),
        data.path("quotations").isArray() ? List.of() : List.of());
  }

  private JsonNode get(long tenantId, String path) {
    try {
      HttpRequest request = HttpRequest.newBuilder()
          .uri(URI.create(baseUrl + path))
          .timeout(Duration.ofSeconds(3))
          .header("X-Tenant-Id", Long.toString(tenantId))
          .GET()
          .build();
      HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        return null;
      }
      return MAPPER.readTree(response.body()).path("data");
    } catch (Exception ex) {
      return null;
    }
  }

  private static CustomerDto toCustomer(JsonNode n) {
    return new CustomerDto(
        n.path("id").asLong(),
        n.path("tenantId").asLong(),
        n.path("customerNo").asText(null),
        n.path("customerType").asText(null),
        n.path("customerName").asText(null),
        n.hasNonNull("email") ? n.path("email").asText() : null,
        n.hasNonNull("ownerUserId") ? n.path("ownerUserId").asLong() : null,
        n.hasNonNull("ownerTeamId") ? n.path("ownerTeamId").asLong() : null,
        CustomerStatus.valueOf(n.path("status").asText("ACTIVE")),
        n.hasNonNull("mergedToCustomerId") ? n.path("mergedToCustomerId").asLong() : null,
        n.path("version").asInt(0));
  }
}
