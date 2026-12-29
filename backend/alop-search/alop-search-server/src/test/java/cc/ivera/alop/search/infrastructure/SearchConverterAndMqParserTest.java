package cc.ivera.alop.search.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.search.api.dto.ReindexJobDto;
import cc.ivera.alop.search.api.dto.SearchDocumentDto;
import cc.ivera.alop.search.api.dto.SearchQueryRequest;
import cc.ivera.alop.search.application.query.SearchDocumentsQueryHandler;
import cc.ivera.alop.search.application.saga.TenantReindexSaga;
import cc.ivera.alop.search.domain.model.VersionedSearchDocument;
import cc.ivera.alop.search.domain.repository.SearchDocumentRepository;
import cc.ivera.alop.search.infrastructure.client.LocalSearchQueryClient;
import cc.ivera.alop.search.infrastructure.integration.InMemorySearchIndexGateway;
import cc.ivera.alop.search.infrastructure.mq.InMemoryEventIdempotencyGuard;
import cc.ivera.alop.search.infrastructure.mq.SearchProjectionMessageParser;
import cc.ivera.alop.search.infrastructure.mq.SearchProjectionMessageParser.SearchProjectionEnvelope;
import cc.ivera.alop.search.infrastructure.persistence.converter.SearchDocumentEntityConverter;
import cc.ivera.alop.search.infrastructure.persistence.entity.SearchDocumentEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class SearchConverterAndMqParserTest {

  @Test
  void convertsBetweenEntityAndDomainModelsWithSafeDefaults() {
    VersionedSearchDocument domain = new VersionedSearchDocument(
        10L, "resource", 42L, "  Unit  42  ", "  office   vip ", "sold", "evt-42", 7L);
    SearchDocumentEntity entity = SearchDocumentEntityConverter.toEntity(
        9001L, domain, LocalDateTime.of(2026, 12, 23, 1, 0));

    assertEquals(9001L, entity.getId());
    assertEquals("RESOURCE", entity.getDocType());
    assertEquals("Unit 42", entity.getTitle());
    assertEquals("office vip", entity.getKeywords());
    assertEquals("SOLD", entity.getStatus());
    assertEquals(7L, entity.getSourceVersion());

    entity.setSourceVersion(null);
    VersionedSearchDocument roundTrip = SearchDocumentEntityConverter.toDomain(entity);
    assertEquals(0L, roundTrip.sourceVersion());
    assertEquals(42L, roundTrip.docId());
    assertEquals(10L, roundTrip.tenantId());
  }

  @Test
  void parsesProjectionEventsAndRejectsMalformedOrUnexpectedPayloads() {
    String agPayload = """
        {"eventId":"evt-1","eventType":"agreement.agreement.closed.v1","tenantId":"10","aggregateVersion":3,
         "data":{"agreementId":201,"agreementNo":"AG-201","customerId":301,"closureReason":"EXPIRED"}}
        """;
    SearchProjectionEnvelope ag = SearchProjectionMessageParser.parse(
        agPayload, SearchProjectionMessageParser.AGREEMENT_CLOSED_EVENT);
    assertEquals(SearchProjectionMessageParser.AGREEMENT_CLOSED_GROUP, ag.consumerGroup());
    assertEquals("AGREEMENT", ag.document().docType());
    assertEquals("CLOSED", ag.document().status());
    assertEquals(3L, ag.document().sourceVersion());

    String soldPayload = """
        {"eventId":"evt-2","eventType":"asset.resource.sold.v1","tenantId":"10","aggregateVersion":4,
         "data":{"assetId":701,"assetCode":"AST-1","resourceUnitId":801,"listingNo":"LST-801","buyerCustomerId":901}}
        """;
    SearchProjectionEnvelope sold = SearchProjectionMessageParser.parse(
        soldPayload, SearchProjectionMessageParser.RESOURCE_SOLD_EVENT);
    assertEquals("RESOURCE", sold.document().docType());
    assertTrue(sold.document().keywords().contains("buyer:901"));

    assertThrows(IllegalArgumentException.class,
        () -> SearchProjectionMessageParser.parse(agPayload, SearchProjectionMessageParser.RESOURCE_SOLD_EVENT));
    assertThrows(IllegalArgumentException.class,
        () -> SearchProjectionMessageParser.parse("{\"eventType\":\"asset.resource.sold.v1\",\"eventId\":\"e\",\"tenantId\":\"10\",\"aggregateVersion\":-1,\"data\":{}}",
            SearchProjectionMessageParser.RESOURCE_SOLD_EVENT));
  }

  @Test
  void guardsEventIdempotencyPerTenantAndConsumerGroup() {
    InMemoryEventIdempotencyGuard guard = new InMemoryEventIdempotencyGuard();
    assertTrue(guard.tryMarkProcessed(10L, "alop-search.agreement-closed", "evt-1"));
    assertFalse(guard.tryMarkProcessed(10L, "alop-search.agreement-closed", "evt-1"));
    // Same eventId in a different tenant or consumer group is independent
    assertTrue(guard.tryMarkProcessed(20L, "alop-search.agreement-closed", "evt-1"));
    assertTrue(guard.tryMarkProcessed(10L, "alop-search.resource-sold", "evt-1"));
    assertEquals(3, guard.processedCount());
    assertTrue(guard.isProcessed(10L, "alop-search.agreement-closed", "evt-1"));
  }

  @Test
  void localSearchQueryClientPaginatesAndTriggersReindex() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:search_cli_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         InputStream ddlIn = SearchConverterAndMqParserTest.class
             .getResourceAsStream("/db/extensions/V100__durable_saga_tables.sql")) {
      for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    JdbcSagaStore sagaStore = new JdbcSagaStore(new AtomicLong(9000L)::incrementAndGet, clock);
    DurableSagaExecutor executor = new DurableSagaExecutor(
        sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), clock);

    List<SearchDocumentRepository.SearchIndexDocument> docs = List.of(
        new SearchDocumentRepository.SearchIndexDocument(10L, "RESOURCE", 1L, "Alpha 1", "k", "ACTIVE", "e1", 1L),
        new SearchDocumentRepository.SearchIndexDocument(10L, "RESOURCE", 2L, "Alpha 2", "k", "ACTIVE", "e2", 1L),
        new SearchDocumentRepository.SearchIndexDocument(10L, "RESOURCE", 3L, "Alpha 3", "k", "ACTIVE", "e3", 1L));
    SearchDocumentRepository repo = new SearchDocumentRepository() {
      @Override
      public void upsert(SearchIndexDocument document, boolean requireNewerVersion) {}

      @Override
      public List<SearchIndexDocument> search(long tenantId, String docType, String query, int limit) {
        return docs.stream().filter(d -> d.tenantId() == tenantId).limit(limit).toList();
      }
    };

    LocalSearchQueryClient client = new LocalSearchQueryClient(
        new SearchDocumentsQueryHandler(repo),
        new TenantReindexSaga(repo, new InMemorySearchIndexGateway(), clock, ds, sagaStore, executor));

    List<SearchDocumentDto> page1 = client.search(new SearchQueryRequest(10L, "RESOURCE", null, null, 1, 2));
    assertEquals(1, page1.size());
    assertEquals(3L, page1.get(0).docId());

    ReindexJobDto job = client.triggerReindex(10L, "RESOURCE", 5L);
    assertEquals("COMPLETED", job.status());
    assertEquals(3L, job.processedCount());
  }
}
