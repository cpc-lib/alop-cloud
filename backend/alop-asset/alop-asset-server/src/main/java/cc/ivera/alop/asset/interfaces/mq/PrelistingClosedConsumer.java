package cc.ivera.alop.asset.interfaces.mq;

import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/**
 * Idempotent RabbitMQ consumer clearing pre-listing flags on
 * {@code alop_asset.resource_listing_profile} when {@code agreement.prelisting.closed.v1}
 * ({@code AWARDED} / {@code CANCELLED}) arrives, removing the「即将可租」badge immediately.
 */
public class PrelistingClosedConsumer {

  public static final String EVENT_TYPE = "agreement.prelisting.closed.v1";
  public static final String CONSUMER_GROUP = "alop-asset.prelisting-closed";

  private static final Logger log = LoggerFactory.getLogger(PrelistingClosedConsumer.class);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DataSource dataSource;
  private final JdbcInboxDeduplicator inbox;
  private final InternalEventContext.Provider internalContextProvider;

  public PrelistingClosedConsumer(
      DataSource dataSource,
      JdbcInboxDeduplicator inbox,
      InternalEventContext.Provider internalContextProvider) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.inbox = Objects.requireNonNull(inbox, "inbox must not be null");
    this.internalContextProvider = Objects.requireNonNull(internalContextProvider, "internalContextProvider must not be null");
  }

  @RabbitListener(
      queues = "${alop.asset.consumer.prelisting-closed-queue:alop-asset.prelisting-closed}",
      ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      processPayload(new String(message.getBody(), StandardCharsets.UTF_8));
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed {} event: {}", EVENT_TYPE, ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing {} event after failure: {}", EVENT_TYPE, ex.getMessage());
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
    if (root == null || !EVENT_TYPE.equals(root.path("eventType").asText(""))) {
      throw new IllegalArgumentException("Unexpected eventType");
    }
    String eventId = root.path("eventId").asText("").trim();
    long tenantId = Long.parseLong(root.path("tenantId").asText("0"));
    long aggregateVersion = root.path("aggregateVersion").asLong(0L);
    JsonNode data = root.path("data");
    if (eventId.isBlank() || tenantId <= 0 || data == null || data.isMissingNode()) {
      throw new IllegalArgumentException("Missing eventId, tenantId, or data");
    }
    long resourceUnitId = data.path("resourceUnitId").asLong(0L);

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        boolean applied = inbox.consume(
            conn, internalContextProvider.context(), "alop-asset", tenantId, CONSUMER_GROUP,
            eventId, aggregateVersion, txConn -> {
              if (resourceUnitId <= 0) {
                return;
              }
              try (PreparedStatement ps = txConn.prepareStatement(
                  "UPDATE resource_listing_profile SET prelisted = 0, prelisting_no = NULL, "
                      + "prelist_available_from = NULL, prelist_asking_rent = NULL, "
                      + "prelist_incumbent_can_bid = 0, prelist_version = ?, data_version = data_version + 1 "
                      + "WHERE tenant_id = ? AND resource_unit_id = ? AND prelist_version < ?")) {
                ps.setLong(1, aggregateVersion);
                ps.setLong(2, tenantId);
                ps.setLong(3, resourceUnitId);
                ps.setLong(4, aggregateVersion);
                ps.executeUpdate();
              } catch (SQLException colEx) {
                if (!isMissingPrelistVersionColumn(colEx)) {
                  throw colEx;
                }
                try (PreparedStatement fallback = txConn.prepareStatement(
                    "UPDATE resource_listing_profile SET prelisted = 0, prelisting_no = NULL, "
                        + "prelist_available_from = NULL, prelist_asking_rent = NULL, "
                        + "prelist_incumbent_can_bid = 0, data_version = data_version + 1 "
                        + "WHERE tenant_id = ? AND resource_unit_id = ?")) {
                  fallback.setLong(1, tenantId);
                  fallback.setLong(2, resourceUnitId);
                  fallback.executeUpdate();
                }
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

  private static boolean isMissingPrelistVersionColumn(SQLException ex) {
    String state = ex.getSQLState();
    int code = ex.getErrorCode();
    String msg = ex.getMessage();
    return "42S22".equals(state) || code == 1054 || code == 42122
        || (msg != null && msg.toUpperCase().contains("PRELIST_VERSION"));
  }
}
