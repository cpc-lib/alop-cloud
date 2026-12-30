package cc.ivera.alop.search.interfaces.mq;

import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.search.domain.repository.SearchDocumentRepository.SearchIndexDocument;
import cc.ivera.alop.search.infrastructure.integration.SearchListingGateway;
import cc.ivera.alop.search.infrastructure.mq.SearchProjectionMessageParser;
import cc.ivera.alop.search.infrastructure.persistence.repository.MyBatisSearchDocumentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer projecting frozen registry events
 * ({@code agreement.agreement.closed.v1}, {@code finance.collection.created.v1},
 * {@code asset.resource.sold.v1}) into {@code alop_search.search_document}
 * inside a single local transaction guarded by {@link JdbcInboxDeduplicator}
 * and monotonic {@code source_version}.
 */
public class SearchProjectionConsumer {

  public static final String AGREEMENT_CLOSED_EVENT = "agreement.agreement.closed.v1";
  public static final String COLLECTION_CREATED_EVENT = "finance.collection.created.v1";
  public static final String RESOURCE_SOLD_EVENT = "asset.resource.sold.v1";
  public static final String LISTING_PUBLISHED_EVENT = "asset.listing.published.v1";
  public static final String LISTING_OFFLINE_EVENT = "asset.listing.offline.v1";
  public static final String PRELISTING_PUBLISHED_EVENT = "agreement.prelisting.published.v1";
  public static final String PRELISTING_CLOSED_EVENT = "agreement.prelisting.closed.v1";

  public static final String AGREEMENT_CLOSED_GROUP = "alop-search.agreement-closed";
  public static final String COLLECTION_CREATED_GROUP = "alop-search.collection-created";
  public static final String RESOURCE_SOLD_GROUP = "alop-search.resource-sold";
  public static final String LISTING_PUBLISHED_GROUP = "alop-search.listing-published";
  public static final String LISTING_OFFLINE_GROUP = "alop-search.listing-offline";
  public static final String PRELISTING_PUBLISHED_GROUP = "alop-search.prelisting-published";
  public static final String PRELISTING_CLOSED_GROUP = "alop-search.prelisting-closed";

  private static final Logger log = LoggerFactory.getLogger(SearchProjectionConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final JdbcInboxDeduplicator inbox;
  private final MyBatisSearchDocumentRepository repository;
  private final InternalEventContext.Provider internalContextProvider;
  private final SearchListingGateway listingGateway;

  public SearchProjectionConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      MyBatisSearchDocumentRepository repository,
      InternalEventContext.Provider internalContextProvider) {
    this(dataSource, inbox, repository, internalContextProvider, null);
  }

  public SearchProjectionConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      MyBatisSearchDocumentRepository repository,
      InternalEventContext.Provider internalContextProvider,
      SearchListingGateway listingGateway) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.listingGateway = listingGateway;
  }

  @RabbitListener(
      queues = "${alop.search.consumer.agreement-closed-queue:alop-search.agreement-closed}",
      ackMode = "MANUAL")
  public void onAgreementClosed(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, AGREEMENT_CLOSED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.search.consumer.collection-created-queue:alop-search.collection-created}",
      ackMode = "MANUAL")
  public void onCollectionCreated(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, COLLECTION_CREATED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.search.consumer.resource-sold-queue:alop-search.resource-sold}",
      ackMode = "MANUAL")
  public void onResourceSold(Message message, Channel channel) throws IOException {
    handleDelivery(message, channel, RESOURCE_SOLD_EVENT);
  }

  @RabbitListener(
      queues = "${alop.search.consumer.listing-published-queue:alop-search.listing-published}",
      ackMode = "MANUAL")
  public void onListingPublished(Message message, Channel channel) throws IOException {
    handleListingDelivery(message, channel, LISTING_PUBLISHED_EVENT);
  }

  @RabbitListener(
      queues = "${alop.search.consumer.listing-offline-queue:alop-search.listing-offline}",
      ackMode = "MANUAL")
  public void onListingOffline(Message message, Channel channel) throws IOException {
    handleListingDelivery(message, channel, LISTING_OFFLINE_EVENT);
  }

  @RabbitListener(
      queues = "${alop.search.consumer.prelisting-published-queue:alop-search.prelisting-published}",
      ackMode = "MANUAL")
  public void onPrelistingPublished(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      String payload = new String(message.getBody(), StandardCharsets.UTF_8);
      processPrelistingPayload(payload);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed prelisting event: {}", ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing prelisting event after transient failure: {}", ex.getMessage());
      channel.basicNack(tag, false, true);
    }
  }

  /**
   * Consumes {@code agreement.prelisting.published.v1} idempotently via Inbox, indexes the
   * {@code PRELISTING} record in {@code search_document}, and partially overlays pre-listing
   * metadata ({@code prelisted=true}, {@code availableFromDate}, {@code incumbentCanBid})
   * onto the existing ES listing document without clearing coverUrl or geo fields.
   */
  public boolean processPrelistingPayload(String payloadJson) throws SQLException {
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
    if (!PRELISTING_PUBLISHED_EVENT.equals(eventType)) {
      throw new IllegalArgumentException("Unexpected eventType: " + eventType);
    }
    String eventId = root.path("eventId").asText("").trim();
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    if (eventId.isBlank() || data == null || data.isMissingNode()) {
      throw new IllegalArgumentException("Missing eventId or data object");
    }
    long prelistingId = requirePositiveLong(data, "prelistingId");
    long resourceUnitId = data.path("resourceUnitId").asLong(0L);
    String listingNo = requireText(data, "listingNo");
    String agreementNo = data.path("agreementNo").asText("").trim();
    String availableFromDate = requireText(data, "availableFromDate");
    BigDecimal askingRent = data.hasNonNull("askingMonthlyRent")
        ? parseDecimalSafe(data.path("askingMonthlyRent").asText("")) : null;
    boolean incumbentCanBid = data.path("incumbentCanBid").asBoolean(true);

    String safeEventId = truncate(eventId, 64);
    String keywords = listingNo + " " + agreementNo + " PRE_LISTED 即将可租 " + availableFromDate
        + (incumbentCanBid ? " 原租户可竞租" : "");
    SearchIndexDocument mysqlDoc = new SearchIndexDocument(
        tenantId, "PRELISTING", prelistingId, listingNo, keywords, "PRE_LISTED", safeEventId, aggregateVersion);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn,
            internalContextProvider.context(),
            "alop-search",
            tenantId,
            PRELISTING_PUBLISHED_GROUP,
            safeEventId,
            aggregateVersion,
            txConn -> {
              boolean docApplied = repository.upsert(txConn, mysqlDoc, true);
              if (docApplied && listingGateway != null && resourceUnitId > 0) {
                listingGateway.markPrelisted(new SearchListingGateway.PrelistingUpdate(
                    tenantId, resourceUnitId, listingNo, availableFromDate,
                    askingRent, incumbentCanBid, safeEventId, aggregateVersion));
              }
            });
        conn.commit();
        committed = true;
        return applied;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  @RabbitListener(
      queues = "${alop.search.consumer.prelisting-closed-queue:alop-search.prelisting-closed}",
      ackMode = "MANUAL")
  public void onPrelistingClosed(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      String payload = new String(message.getBody(), StandardCharsets.UTF_8);
      processPrelistingClosedPayload(payload);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed prelisting closed event: {}", ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing prelisting closed event after transient failure: {}", ex.getMessage());
      channel.basicNack(tag, false, true);
    }
  }

  /**
   * Consumes {@code agreement.prelisting.closed.v1} ({@code AWARDED} / {@code CANCELLED})
   * idempotently via Inbox, updates the {@code PRELISTING} document status, and clears the
   * ES {@code prelisted} flags without deleting the listing or clearing {@code coverUrl}.
   */
  public boolean processPrelistingClosedPayload(String payloadJson) throws SQLException {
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
    if (!PRELISTING_CLOSED_EVENT.equals(eventType)) {
      throw new IllegalArgumentException("Unexpected eventType: " + eventType);
    }
    String eventId = root.path("eventId").asText("").trim();
    long tenantId = parsePositiveLong(root.path("tenantId").asText(""), "tenantId");
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    if (eventId.isBlank() || data == null || data.isMissingNode()) {
      throw new IllegalArgumentException("Missing eventId or data object");
    }
    long prelistingId = requirePositiveLong(data, "prelistingId");
    long resourceUnitId = data.path("resourceUnitId").asLong(0L);
    String listingNo = requireText(data, "listingNo");
    String closeReason = data.path("closeReason").asText("CANCELLED").trim().toUpperCase();
    String targetStatus = "AWARDED".equals(closeReason) ? "AWARDED" : "CANCELLED";

    String safeEventId = truncate(eventId, 64);
    String keywords = listingNo + " " + targetStatus;
    SearchIndexDocument mysqlDoc = new SearchIndexDocument(
        tenantId, "PRELISTING", prelistingId, listingNo, keywords, targetStatus, safeEventId, aggregateVersion);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn,
            internalContextProvider.context(),
            "alop-search",
            tenantId,
            PRELISTING_CLOSED_GROUP,
            safeEventId,
            aggregateVersion,
            txConn -> {
              boolean docApplied = repository.upsert(txConn, mysqlDoc, true);
              if (docApplied && listingGateway != null && resourceUnitId > 0) {
                listingGateway.clearPrelisted(tenantId, resourceUnitId);
              }
            });
        conn.commit();
        committed = true;
        return applied;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private static BigDecimal parseDecimalSafe(String raw) {
    if (raw == null || raw.isBlank()) return null;
    try {
      return new BigDecimal(raw.trim());
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private void handleListingDelivery(Message message, Channel channel, String expectedEventType) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      String payload = new String(message.getBody(), StandardCharsets.UTF_8);
      processListingPayload(payload, expectedEventType);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed {} listing projection event: {}", expectedEventType, ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing {} listing projection event after transient failure: {}", expectedEventType, ex.getMessage());
      channel.basicNack(tag, false, true);
    }
  }

  /**
   * Consumes {@code asset.listing.published.v1} or {@code asset.listing.offline.v1} with
   * Inbox deduplication and monotonic {@code external_gte} projection into Elasticsearch
   * (plus MySQL {@code search_document} read model). Never physically deletes offlined listings.
   */
  public boolean processListingPayload(String payloadJson, String expectedEventType) throws SQLException {
    SearchProjectionMessageParser.ListingProjectionEnvelope env =
        SearchProjectionMessageParser.parseListingEvent(payloadJson, expectedEventType);
    var domainDoc = env.listingDocument();
    var versioned = domainDoc.toSearchDocument();
    SearchIndexDocument mysqlDoc = new SearchIndexDocument(
        versioned.tenantId(), versioned.docType(), versioned.docId(),
        versioned.title(), versioned.keywords(), versioned.status(),
        env.eventId(), env.aggregateVersion());

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn,
            internalContextProvider.context(),
            "alop-search",
            env.tenantId(),
            env.consumerGroup(),
            env.eventId(),
            env.aggregateVersion(),
            txConn -> {
              repository.upsert(txConn, mysqlDoc, true);
              if (listingGateway != null) {
                listingGateway.upsertVersioned(domainDoc);
              }
            });
        conn.commit();
        committed = true;
        return applied;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private void handleDelivery(Message message, Channel channel, String expectedEventType) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      String payload = new String(message.getBody(), StandardCharsets.UTF_8);
      processPayload(payload, expectedEventType);
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed {} search projection event: {}", expectedEventType, ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing {} search projection event after transient failure: {}", expectedEventType, ex.getMessage());
      channel.basicNack(tag, false, true);
    }
  }

  public boolean processPayload(String payloadJson, String expectedEventType) throws SQLException {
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

    String safeEventId = truncate(eventId, 64);
    ProjectedEvent projected = project(eventType, tenantId, safeEventId, aggregateVersion, data);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn,
            internalContextProvider.context(),
            "alop-search",
            tenantId,
            projected.consumerGroup(),
            safeEventId,
            aggregateVersion,
            txConn -> repository.upsert(txConn, projected.document(), true));
        conn.commit();
        committed = true;
        return applied;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private record ProjectedEvent(String consumerGroup, SearchIndexDocument document) {}

  private static ProjectedEvent project(
      String eventType, long tenantId, String eventId, long aggregateVersion, JsonNode data) {
    return switch (eventType) {
      case AGREEMENT_CLOSED_EVENT -> {
        long agreementId = requirePositiveLong(data, "agreementId");
        String agreementNo = requireText(data, "agreementNo");
        long customerId = requirePositiveLong(data, "customerId");
        String closureReason = requireText(data, "closureReason");
        String keywords = agreementNo + " CLOSED " + closureReason + " customer:" + customerId;
        yield new ProjectedEvent(
            AGREEMENT_CLOSED_GROUP,
            new SearchIndexDocument(
                tenantId, "AGREEMENT", agreementId, agreementNo, keywords, "CLOSED", eventId, aggregateVersion));
      }
      case COLLECTION_CREATED_EVENT -> {
        long collectionId = requirePositiveLong(data, "collectionId");
        String sourceType = requireText(data, "sourceType");
        String sourceId = requireText(data, "sourceId");
        long customerId = requirePositiveLong(data, "customerId");
        String amount = requireText(data, "amount");
        String currency = requireText(data, "currency");
        String title = sourceType + ":" + sourceId;
        String keywords = sourceType + " " + sourceId + " " + amount + " " + currency + " customer:" + customerId;
        yield new ProjectedEvent(
            COLLECTION_CREATED_GROUP,
            new SearchIndexDocument(
                tenantId, "COLLECTION", collectionId, title, keywords, "ACTIVE", eventId, aggregateVersion));
      }
      case RESOURCE_SOLD_EVENT -> {
        long assetId = requirePositiveLong(data, "assetId");
        String assetCode = requireText(data, "assetCode");
        long resourceUnitId = requirePositiveLong(data, "resourceUnitId");
        String listingNo = requireText(data, "listingNo");
        JsonNode buyerNode = data.path("buyerCustomerId");
        String buyerSuffix = (buyerNode.isNumber() && buyerNode.asLong() > 0)
            ? (" buyer:" + buyerNode.asLong()) : "";
        String title = assetCode + " " + listingNo;
        String keywords = assetCode + " " + listingNo + " SOLD asset:" + assetId + buyerSuffix;
        yield new ProjectedEvent(
            RESOURCE_SOLD_GROUP,
            new SearchIndexDocument(
                tenantId, "RESOURCE", resourceUnitId, title, keywords, "SOLD", eventId, aggregateVersion));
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

  private static String truncate(String value, int maxLen) {
    return value.length() <= maxLen ? value : value.substring(0, maxLen);
  }
}
