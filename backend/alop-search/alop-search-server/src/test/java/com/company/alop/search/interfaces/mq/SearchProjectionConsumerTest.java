package com.company.alop.search.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.search.infrastructure.persistence.mapper.SearchDocumentMapper;
import com.company.alop.search.infrastructure.persistence.repository.MyBatisSearchDocumentRepository;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class SearchProjectionConsumerTest {

  @Test
  void projectsAgreementClosedCollectionCreatedAndResourceSoldWithIdempotencyAndVersionGuard() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:searchmq_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE search_document (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, doc_type VARCHAR(64) NOT NULL, doc_id BIGINT NOT NULL, title VARCHAR(512) NOT NULL, keywords TEXT NULL, status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE', source_event_id VARCHAR(64) NULL, source_version BIGINT NOT NULL DEFAULT 0, updated_at TIMESTAMP(3) NOT NULL, UNIQUE KEY uk_search_doc (tenant_id, doc_type, doc_id))");
    }

    DataSource mysqlCompatDs = mysqlDuplicateCodeProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-search");
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(36);
    SqlSessionFactory sessionFactory = MybatisSqlSessionFactoryHelper.build(
        mysqlCompatDs, List.of(SearchDocumentMapper.class), List.of("mapper/SearchDocumentMapper.xml"));
    MyBatisSearchDocumentRepository repo = new MyBatisSearchDocumentRepository(
        sessionFactory, new AtomicLong(9000L)::incrementAndGet, Clock.systemUTC());
    SearchProjectionConsumer consumer = new SearchProjectionConsumer(
        mysqlCompatDs, new JdbcInboxDeduplicator(ids), repo, provider);

    String agClosedV3 = """
        {"eventId":"evt-ag-close-3","eventType":"agreement.agreement.closed.v1","eventVersion":"1.0",
         "aggregateType":"Agreement","aggregateId":"201","aggregateVersion":3,
         "tenantId":"10","traceId":"tr-1","occurredAt":"2026-12-19T00:00:00Z",
         "data":{"agreementId":201,"agreementNo":"AG-2026-201","customerId":301,
                 "closedAt":"2026-12-19T00:00:00Z","closureReason":"NORMAL_EXPIRY","settlementCompleted":true}}
        """;
    String agClosedStaleV2 = """
        {"eventId":"evt-ag-close-2","eventType":"agreement.agreement.closed.v1","eventVersion":"1.0",
         "aggregateType":"Agreement","aggregateId":"201","aggregateVersion":2,
         "tenantId":"10","traceId":"tr-2","occurredAt":"2026-12-18T00:00:00Z",
         "data":{"agreementId":201,"agreementNo":"AG-STALE-OLD","customerId":301,
                 "closedAt":"2026-12-18T00:00:00Z","closureReason":"STALE_REASON"}}
        """;
    String collectionPayload = """
        {"eventId":"evt-col-1","eventType":"finance.collection.created.v1","eventVersion":"1.0",
         "aggregateType":"Collection","aggregateId":"501","aggregateVersion":1,
         "tenantId":"10","traceId":"tr-3","occurredAt":"2026-12-19T00:00:00Z",
         "data":{"collectionId":501,"sourceType":"PAYMENT","sourceId":"PAY-1001",
                 "customerId":301,"amount":"9500.00","currency":"CNY"}}
        """;
    String resourceSoldPayload = """
        {"eventId":"evt-sold-1","eventType":"asset.resource.sold.v1","eventVersion":"1.0",
         "aggregateType":"Asset","aggregateId":"701","aggregateVersion":4,
         "tenantId":"10","traceId":"tr-4","occurredAt":"2026-12-19T00:00:00Z",
         "data":{"assetId":701,"assetCode":"AST-A1","resourceUnitId":801,
                 "soldAt":"2026-12-19T00:00:00Z","listingNo":"LST-801","buyerCustomerId":901}}
        """;

    assertTrue(consumer.processPayload(agClosedV3, SearchProjectionConsumer.AGREEMENT_CLOSED_EVENT));
    assertFalse(consumer.processPayload(agClosedV3, SearchProjectionConsumer.AGREEMENT_CLOSED_EVENT));
    // Stale lower aggregateVersion must NOT overwrite newer projection
    assertTrue(consumer.processPayload(agClosedStaleV2, SearchProjectionConsumer.AGREEMENT_CLOSED_EVENT));
    assertTrue(consumer.processPayload(collectionPayload, SearchProjectionConsumer.COLLECTION_CREATED_EVENT));
    assertFalse(consumer.processPayload(collectionPayload, SearchProjectionConsumer.COLLECTION_CREATED_EVENT));
    assertTrue(consumer.processPayload(resourceSoldPayload, SearchProjectionConsumer.RESOURCE_SOLD_EVENT));
    assertFalse(consumer.processPayload(resourceSoldPayload, SearchProjectionConsumer.RESOURCE_SOLD_EVENT));

    assertThrows(IllegalArgumentException.class,
        () -> consumer.processPayload(collectionPayload, SearchProjectionConsumer.AGREEMENT_CLOSED_EVENT));
    assertThrows(IllegalArgumentException.class,
        () -> consumer.processPayload("{\"eventType\":\"asset.resource.sold.v1\",\"eventId\":\"x\",\"tenantId\":\"10\",\"data\":{}}",
            SearchProjectionConsumer.RESOURCE_SOLD_EVENT));

    var agDocs = repo.search(10L, "AGREEMENT", "AG-2026-201", 10);
    assertEquals(1, agDocs.size());
    assertEquals("CLOSED", agDocs.get(0).status());
    assertEquals(3L, agDocs.get(0).sourceVersion());
    assertTrue(repo.search(10L, "AGREEMENT", "STALE", 10).isEmpty());

    var colDocs = repo.search(10L, "COLLECTION", "PAY-1001", 10);
    assertEquals(1, colDocs.size());
    assertTrue(colDocs.get(0).keywords().contains("9500.00"));

    var resDocs = repo.search(10L, "RESOURCE", "LST-801", 10);
    assertEquals(1, resDocs.size());
    assertEquals("SOLD", resDocs.get(0).status());
    assertTrue(resDocs.get(0).keywords().contains("buyer:901"));

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM mq_inbox WHERE tenant_id = 10")) {
      rs.next();
      assertEquals(4, rs.getInt(1));
    }
  }

  private static DataSource mysqlDuplicateCodeProxy(DataSource delegate) {
    return (DataSource) Proxy.newProxyInstance(
        SearchProjectionConsumerTest.class.getClassLoader(),
        new Class<?>[] {DataSource.class},
        (p, method, args) -> {
          Object out = invoke(delegate, method, args);
          if ("getConnection".equals(method.getName()) && out instanceof Connection conn) {
            return Proxy.newProxyInstance(
                SearchProjectionConsumerTest.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (cp, cm, ca) -> {
                  Object co = invoke(conn, cm, ca);
                  if ("prepareStatement".equals(cm.getName()) && co instanceof PreparedStatement ps) {
                    return Proxy.newProxyInstance(
                        SearchProjectionConsumerTest.class.getClassLoader(),
                        new Class<?>[] {PreparedStatement.class},
                        (pp, pm, pa) -> {
                          try {
                            return invoke(ps, pm, pa);
                          } catch (SQLException ex) {
                            if (ex.getErrorCode() == 23505) {
                              throw new SQLException(ex.getMessage(), "23000", 1062, ex);
                            }
                            throw ex;
                          }
                        });
                  }
                  return co;
                });
          }
          return out;
        });
  }

  private static Object invoke(Object target, Method method, Object[] args) throws Exception {
    try {
      return method.invoke(target, args);
    } catch (InvocationTargetException ex) {
      Throwable cause = ex.getCause();
      if (cause instanceof Exception e) {
        throw e;
      }
      if (cause instanceof Error err) {
        throw err;
      }
      throw ex;
    }
  }
}
