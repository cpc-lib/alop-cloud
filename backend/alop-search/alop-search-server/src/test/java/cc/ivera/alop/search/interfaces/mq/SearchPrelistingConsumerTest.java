package cc.ivera.alop.search.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.search.domain.listingindex.ListingSearchDocument;
import cc.ivera.alop.search.infrastructure.integration.InMemoryListingSearchGateway;
import cc.ivera.alop.search.infrastructure.persistence.mapper.SearchDocumentMapper;
import cc.ivera.alop.search.infrastructure.persistence.repository.MyBatisSearchDocumentRepository;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

public class SearchPrelistingConsumerTest {

  public static Timestamp utcNow(int precision) {
    return Timestamp.from(Instant.now());
  }

  private static InternalEventContext.Provider provider() throws Exception {
    Method m = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    m.setAccessible(true);
    return (InternalEventContext.Provider) m.invoke(null, "alop-search");
  }

  @Test
  void consumesPrelistingEventIdempotentlyAndPreservesCoverUrl() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:srchpre_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"cc.ivera.alop.search.interfaces.mq.SearchPrelistingConsumerTest.utcNow\"");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(128) NOT NULL, aggregate_version BIGINT NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, created_at TIMESTAMP NULL, UNIQUE (tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE search_document (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, doc_type VARCHAR(32) NOT NULL, doc_id BIGINT NOT NULL, title VARCHAR(256) NOT NULL, keywords VARCHAR(1024) NULL, status VARCHAR(32) NOT NULL, source_event_id VARCHAR(64) NULL, source_version BIGINT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL, UNIQUE (tenant_id, doc_type, doc_id))");
    }

    InMemoryListingSearchGateway gateway = new InMemoryListingSearchGateway();
    gateway.upsertVersioned(new ListingSearchDocument(
        100L, 9001L, "APT-A101", 101L, "云栖公寓 A101", "PUBLISHED", "evt-base", 2L,
        "APARTMENT_UNIT", "SHANGHAI", "上海", "静安", new BigDecimal("6500.00"),
        new BigDecimal("60.00"), "SOUTH", 300, "静安寺", null, null, "近地铁",
        "http://rustfs:9000/alop-listings-public/9001-cover.jpg"));

    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(36);
    var sf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(SearchDocumentMapper.class), List.of("mapper/SearchDocumentMapper.xml"));
    SearchProjectionConsumer consumer = new SearchProjectionConsumer(
        ds, new JdbcInboxDeduplicator(ids),
        new MyBatisSearchDocumentRepository(sf, ids::nextId, Clock.systemUTC()), provider(), gateway);

    String json = "{\"eventId\":\"evt-pre-9001\",\"eventType\":\"agreement.prelisting.published.v1\","
        + "\"tenantId\":\"100\",\"aggregateVersion\":0,\"data\":{"
        + "\"prelistingId\":777,\"listingNo\":\"PRE-988003-777\",\"agreementId\":988003,"
        + "\"agreementNo\":\"AGR-2026-MOVE-OUT\",\"resourceUnitId\":9001,"
        + "\"askingMonthlyRent\":\"10500.00\",\"availableFromDate\":\"2027-01-01\",\"incumbentCanBid\":true}}";

    assertTrue(consumer.processPrelistingPayload(json));
    // Duplicate delivery ignored by Inbox
    assertFalse(consumer.processPrelistingPayload(json));

    ListingSearchDocument updated = gateway.findRaw(100L, 9001L).orElseThrow();
    assertEquals(Boolean.TRUE, updated.prelisted());
    assertEquals("PRE-988003-777", updated.prelistingNo());
    assertEquals("2027-01-01", updated.availableFromDate());
    assertEquals(new BigDecimal("10500.00"), updated.prelistAskingRent());
    assertEquals(Boolean.TRUE, updated.incumbentCanBid());
    // Cover URL preserved!
    assertEquals("http://rustfs:9000/alop-listings-public/9001-cover.jpg", updated.coverUrl());

    // Now consume prelisting closed event -> clears prelisted flags while preserving coverUrl
    String closedJson = "{\"eventId\":\"evt-pre-close-9001\",\"eventType\":\"agreement.prelisting.closed.v1\","
        + "\"tenantId\":\"100\",\"aggregateVersion\":1,\"data\":{"
        + "\"prelistingId\":777,\"listingNo\":\"PRE-988003-777\",\"agreementId\":988003,"
        + "\"resourceUnitId\":9001,\"closeReason\":\"AWARDED\",\"winningBidId\":999}}";
    assertTrue(consumer.processPrelistingClosedPayload(closedJson));
    assertFalse(consumer.processPrelistingClosedPayload(closedJson));

    ListingSearchDocument cleared = gateway.findRaw(100L, 9001L).orElseThrow();
    assertEquals(Boolean.FALSE, cleared.prelisted());
    assertEquals(Boolean.FALSE, cleared.incumbentCanBid());
    assertEquals(null, cleared.availableFromDate());
    assertEquals(null, cleared.prelistingNo());
    assertEquals("http://rustfs:9000/alop-listings-public/9001-cover.jpg", cleared.coverUrl());
  }
}
