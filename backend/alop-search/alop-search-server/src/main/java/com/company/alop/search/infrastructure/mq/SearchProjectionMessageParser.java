package com.company.alop.search.infrastructure.mq;

import com.company.alop.search.domain.agreementindex.AgreementSearchDocument;
import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.resourceindex.ResourceSearchDocument;
import com.company.alop.search.domain.service.KeywordTokenizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Parser converting frozen ALOP Cloud event JSON envelopes into typed, normalized
 * {@link VersionedSearchDocument} projection envelopes.
 */
public final class SearchProjectionMessageParser {

  public static final String AGREEMENT_CLOSED_EVENT = "agreement.agreement.closed.v1";
  public static final String COLLECTION_CREATED_EVENT = "finance.collection.created.v1";
  public static final String RESOURCE_SOLD_EVENT = "asset.resource.sold.v1";

  public static final String AGREEMENT_CLOSED_GROUP = "alop-search.agreement-closed";
  public static final String COLLECTION_CREATED_GROUP = "alop-search.collection-created";
  public static final String RESOURCE_SOLD_GROUP = "alop-search.resource-sold";

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private SearchProjectionMessageParser() {}

  public record SearchProjectionEnvelope(
      String eventId,
      String eventType,
      long tenantId,
      long aggregateVersion,
      String consumerGroup,
      VersionedSearchDocument document) {}

  public static SearchProjectionEnvelope parse(String payloadJson, String expectedEventType) {
    if (payloadJson == null || payloadJson.isBlank()) {
      throw new IllegalArgumentException("Empty JSON event payload");
    }
    JsonNode root;
    try {
      root = MAPPER.readTree(payloadJson);
    } catch (Exception ex) {
      throw new IllegalArgumentException("Invalid JSON event payload", ex);
    }
    if (root == null) {
      throw new IllegalArgumentException("Empty JSON event payload");
    }
    String eventType = root.path("eventType").asText("");
    if (expectedEventType != null && !expectedEventType.equals(eventType)) {
      throw new IllegalArgumentException("Unexpected eventType: " + eventType);
    }
    String eventId = root.path("eventId").asText("").trim();
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    if (aggregateVersion < 0) {
      throw new IllegalArgumentException("aggregateVersion must be non-negative");
    }
    JsonNode data = root.path("data");
    if (eventId.isBlank() || data == null || data.isMissingNode()) {
      throw new IllegalArgumentException("Missing eventId or data object");
    }
    String safeEventId = eventId.length() <= 64 ? eventId : eventId.substring(0, 64);

    return switch (eventType) {
      case AGREEMENT_CLOSED_EVENT -> {
        long agreementId = requirePositiveLong(data, "agreementId");
        String agreementNo = requireText(data, "agreementNo");
        long customerId = requirePositiveLong(data, "customerId");
        String closureReason = requireText(data, "closureReason");
        VersionedSearchDocument doc = new AgreementSearchDocument(
            tenantId, agreementId, agreementNo, customerId, "CLOSED", closureReason, safeEventId, aggregateVersion)
            .toSearchDocument();
        yield new SearchProjectionEnvelope(
            safeEventId, eventType, tenantId, aggregateVersion, AGREEMENT_CLOSED_GROUP, doc);
      }
      case COLLECTION_CREATED_EVENT -> {
        long collectionId = requirePositiveLong(data, "collectionId");
        String sourceType = requireText(data, "sourceType");
        String sourceId = requireText(data, "sourceId");
        long customerId = requirePositiveLong(data, "customerId");
        String amount = requireText(data, "amount");
        String currency = requireText(data, "currency");
        String title = sourceType + ":" + sourceId;
        String keywords = KeywordTokenizer.joinKeywords(
            sourceType, sourceId, amount, currency, "customer:" + customerId);
        VersionedSearchDocument doc = new VersionedSearchDocument(
            tenantId, "COLLECTION", collectionId, title, keywords, "ACTIVE", safeEventId, aggregateVersion);
        yield new SearchProjectionEnvelope(
            safeEventId, eventType, tenantId, aggregateVersion, COLLECTION_CREATED_GROUP, doc);
      }
      case RESOURCE_SOLD_EVENT -> {
        long assetId = requirePositiveLong(data, "assetId");
        String assetCode = requireText(data, "assetCode");
        long resourceUnitId = requirePositiveLong(data, "resourceUnitId");
        String listingNo = requireText(data, "listingNo");
        JsonNode buyerNode = data.path("buyerCustomerId");
        Long buyerId = (buyerNode.isNumber() && buyerNode.asLong() > 0) ? buyerNode.asLong() : null;
        VersionedSearchDocument doc = new ResourceSearchDocument(
            tenantId, resourceUnitId, assetId, assetCode, listingNo, buyerId, "SOLD", safeEventId, aggregateVersion)
            .toSearchDocument();
        yield new SearchProjectionEnvelope(
            safeEventId, eventType, tenantId, aggregateVersion, RESOURCE_SOLD_GROUP, doc);
      }
      default -> throw new IllegalArgumentException("Unsupported eventType: " + eventType);
    };
  }

  private static long requirePositiveLong(JsonNode data, String field) {
    long value = data.path(field).asLong(0L);
    if (value <= 0) {
      throw new IllegalArgumentException("Missing positive " + field);
    }
    return value;
  }

  private static String requireText(JsonNode data, String field) {
    String value = data.path(field).asText("").trim();
    if (value.isBlank()) {
      throw new IllegalArgumentException("Missing required field: " + field);
    }
    return value;
  }

  private static long parsePositiveLong(String raw, String fieldName) {
    if (raw == null || raw.isBlank()) {
      throw new IllegalArgumentException(fieldName + " is required");
    }
    try {
      long value = Long.parseLong(raw.trim());
      if (value <= 0) {
        throw new IllegalArgumentException(fieldName + " must be positive");
      }
      return value;
    } catch (NumberFormatException ex) {
      throw new IllegalArgumentException("Invalid numeric " + fieldName + ": " + raw, ex);
    }
  }
}
