package cc.ivera.alop.asset.interfaces.mq;

import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ResourceUnitRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetMapper;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer handling {@code sales.title.transferred.v1} events:
 * records inbox deduplication and triggers {@link AssetHierarchyService#markResourceSold}
 * so the frozen {@code asset.resource.sold.v1} event propagates to Search/CRM/Agreement.
 */
public class SaleTitleTransferredConsumer {

  public static final String CONSUMER_GROUP = "alop-asset.sale-title-transferred";
  private static final Logger log = LoggerFactory.getLogger(SaleTitleTransferredConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final SqlSessionFactory sqlSessionFactory;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;
  private final AssetHierarchyService hierarchyService;

  public SaleTitleTransferredConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      AssetHierarchyService hierarchyService) {
    this(
        dataSource,
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(AssetMapper.class),
            List.of("mapper/AssetMapper.xml")),
        inbox,
        internalContextProvider,
        hierarchyService);
  }

  public SaleTitleTransferredConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider,
      AssetHierarchyService hierarchyService) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
    this.hierarchyService = Objects.requireNonNull(hierarchyService, "hierarchyService must not be null");
  }

  @RabbitListener(queues = "${alop.asset.consumer.title-transferred-queue:alop-asset.title-transferred}", ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      processPayload(new String(message.getBody(), StandardCharsets.UTF_8));
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed sales.title.transferred.v1 message: {}", ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing sales.title.transferred.v1 message after failure: {}", ex.getMessage());
      channel.basicNack(tag, false, true);
    }
  }

  public boolean processPayload(String payloadJson) throws SQLException {
    JsonNode root;
    try {
      root = MAPPER.readTree(payloadJson);
    } catch (Exception ex) {
      throw new IllegalArgumentException("Invalid JSON event payload", ex);
    }
    if (root == null || !"sales.title.transferred.v1".equals(root.path("eventType").asText())) {
      throw new IllegalArgumentException("Unsupported eventType");
    }
    String eventId = root.path("eventId").asText("");
    long tenantId = Long.parseLong(root.path("tenantId").asText("0"));
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    long resourceUnitId = data.path("resourceUnitId").asLong(0L);
    String listingNo = data.path("contractNo").asText("");
    Long buyerCustomerId = data.hasNonNull("buyerCustomerId") ? data.path("buyerCustomerId").asLong() : null;
    if (eventId.isBlank() || tenantId <= 0 || resourceUnitId <= 0 || listingNo.isBlank()) {
      throw new IllegalArgumentException("Missing required sales.title.transferred.v1 fields");
    }

    boolean claimed;
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        claimed = inbox.consume(
            conn, internalContextProvider.context(), "alop-asset", tenantId, CONSUMER_GROUP,
            eventId, aggregateVersion, txConn -> {
              // Execute read + markResourceSold + outbox enqueue atomically inside the inbox TX (P0-11).
              SqlSession txSession = sqlSessionFactory.openSession(txConn);
              ResourceUnitRowEntity r;
              try {
                r = txSession.getMapper(AssetMapper.class)
                    .findResourceUnitSaleStatus(tenantId, resourceUnitId);
              } finally {
                txSession.clearCache();
              }
              if (r == null) {
                throw new IllegalArgumentException("Resource unit not found: " + resourceUnitId);
              }
              if (!"SOLD".equals(r.getSaleStatus())) {
                int expectedVersion = r.getVersion() == null ? 0 : r.getVersion();
                hierarchyService.markResourceSoldOnConnection(
                    txConn, tenantId, resourceUnitId, expectedVersion, listingNo, buyerCustomerId);
              }
            });
        conn.commit();
        committed = true;
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
    return claimed;
  }
}
