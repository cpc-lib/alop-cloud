package cc.ivera.alop.crm.infrastructure.client;

import cc.ivera.alop.crm.api.client.CrmClient;
import cc.ivera.alop.crm.api.dto.Customer360Dto;
import cc.ivera.alop.crm.api.dto.CustomerDto;
import cc.ivera.alop.crm.api.dto.OpportunityDto;
import cc.ivera.alop.crm.api.dto.QuotationDto;
import cc.ivera.alop.crm.api.dto.ViewingDto;
import cc.ivera.alop.crm.api.enums.CustomerStatus;
import cc.ivera.alop.crm.api.enums.OpportunityStage;
import cc.ivera.alop.crm.api.enums.QuotationStatus;
import cc.ivera.alop.crm.api.enums.ViewingStatus;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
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
 * Read-only HTTP client for internal CRM endpoints.
 *
 * <p>Only HTTP 404 maps to an empty result. Rejected internal credentials raise
 * {@code INTERNAL_AUTH_FAILED} and transport/protocol failures raise
 * {@code DEPENDENCY_UNAVAILABLE}; authentication failures are never reported as "customer does
 * not exist".
 */
public class HttpCrmClient implements CrmClient {

  private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";
  private static final String TENANT_HEADER = "X-Tenant-Id";
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);

  private final String baseUrl;
  private final HttpClient httpClient;
  private final String internalToken;

  public HttpCrmClient(String baseUrl) {
    this(baseUrl, HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(), null);
  }

  public HttpCrmClient(String baseUrl, String internalToken) {
    this(baseUrl, HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(), internalToken);
  }

  public HttpCrmClient(String baseUrl, HttpClient httpClient) {
    this(baseUrl, httpClient, null);
  }

  public HttpCrmClient(String baseUrl, HttpClient httpClient, String internalToken) {
    this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    this.internalToken = internalToken;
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
    CustomerDto customer = data.path("customer").isObject()
        ? toCustomer(data.path("customer")) : null;
    return new Customer360Dto(tenantId, customerId, customer,
        toList(data.path("opportunities"), HttpCrmClient::toOpportunity),
        toList(data.path("viewings"), HttpCrmClient::toViewing),
        toList(data.path("quotations"), HttpCrmClient::toQuotation));
  }

  /** Returns the {@code data} node, or {@code null} when the downstream reports 404. */
  private JsonNode get(long tenantId, String path) {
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
      JsonNode data = MAPPER.readTree(response.body()).path("data");
      return data.isMissingNode() || data.isNull() ? null : data;
    } catch (JsonProcessingException ex) {
      throw new BusinessException(CommonErrors.DEPENDENCY_UNAVAILABLE);
    }
  }

  private static <T> List<T> toList(JsonNode array, java.util.function.Function<JsonNode, T> mapper) {
    if (!array.isArray()) {
      return List.of();
    }
    List<T> out = new ArrayList<>();
    for (JsonNode node : array) {
      out.add(mapper.apply(node));
    }
    return out;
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

  private static OpportunityDto toOpportunity(JsonNode n) {
    return new OpportunityDto(
        n.path("id").asLong(),
        n.path("tenantId").asLong(),
        n.path("opportunityNo").asText(null),
        n.path("customerId").asLong(),
        n.path("opportunityType").asText(null),
        OpportunityStage.valueOf(n.path("stage").asText("NEW")),
        n.hasNonNull("lostReasonCode") ? n.path("lostReasonCode").asText() : null,
        n.hasNonNull("lostReason") ? n.path("lostReason").asText() : null,
        n.hasNonNull("ownerUserId") ? n.path("ownerUserId").asLong() : null,
        n.path("version").asInt(0),
        n.hasNonNull("stageEnterAt") ? Instant.parse(n.path("stageEnterAt").asText()) : null);
  }

  private static ViewingDto toViewing(JsonNode n) {
    return new ViewingDto(
        n.path("id").asLong(),
        n.path("tenantId").asLong(),
        n.path("viewingNo").asText(null),
        n.path("customerId").asLong(),
        n.hasNonNull("opportunityId") ? n.path("opportunityId").asLong() : null,
        n.hasNonNull("appointmentTime") ? Instant.parse(n.path("appointmentTime").asText()) : null,
        n.path("advisorId").asLong(),
        ViewingStatus.valueOf(n.path("status").asText("PENDING")),
        n.hasNonNull("intentionLevel") ? n.path("intentionLevel").asText() : null,
        n.hasNonNull("customerFeedback") ? n.path("customerFeedback").asText() : null,
        n.hasNonNull("completedAt") ? Instant.parse(n.path("completedAt").asText()) : null);
  }

  private static QuotationDto toQuotation(JsonNode n) {
    return new QuotationDto(
        n.path("id").asLong(),
        n.path("tenantId").asLong(),
        n.path("quotationNo").asText(null),
        n.path("customerId").asLong(),
        n.path("opportunityId").asLong(),
        n.path("currentVersionNo").asInt(0),
        QuotationStatus.valueOf(n.path("status").asText("DRAFT")),
        n.path("version").asInt(0),
        null);
  }
}
