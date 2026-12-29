package cc.ivera.alop.search.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.search.api.dto.ReindexJobDto;
import cc.ivera.alop.search.api.enums.ReindexJobStatus;
import cc.ivera.alop.search.application.command.StartReindexCommand;
import cc.ivera.alop.search.domain.model.TenantIndexNamespace;
import cc.ivera.alop.search.domain.model.VersionedSearchDocument;
import cc.ivera.alop.search.domain.reindex.ReindexJob;
import cc.ivera.alop.search.domain.repository.SearchDocumentRepository;
import cc.ivera.alop.search.domain.specification.SearchFilterSpecification;
import cc.ivera.alop.search.infrastructure.integration.InMemorySearchIndexGateway;
import cc.ivera.alop.search.infrastructure.integration.SearchIndexGateway;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ReindexJobAndSagaTest {

  private static final Instant T0 = Instant.parse("2026-12-23T00:00:00Z");

  @Test
  void enforcesReindexJobStateMachineTransitions() {
    TenantIndexNamespace ns = TenantIndexNamespace.forDocType(10L, "RESOURCE", 1L);
    ReindexJob job = new ReindexJob("job-1", 10L, ns, "RESOURCE");
    assertEquals(ReindexJobStatus.PENDING, job.getStatus());

    // Invalid jumps from PENDING must fail without mutating state
    assertThrows(IllegalStateException.class, job::beginSwitch);
    assertThrows(IllegalStateException.class, () -> job.complete(T0));
    assertEquals(ReindexJobStatus.PENDING, job.getStatus());

    job.start(T0);
    assertEquals(ReindexJobStatus.RUNNING, job.getStatus());
    job.recordProcessed(12L, 3L);
    assertEquals(12L, job.getProcessedCount());
    assertEquals(3L, job.getRejectedStaleCount());

    job.beginSwitch();
    assertEquals(ReindexJobStatus.SWITCHING, job.getStatus());
    job.complete(T0.plusSeconds(10));
    assertEquals(ReindexJobStatus.COMPLETED, job.getStatus());

    // Terminal state cannot restart or cancel
    assertThrows(IllegalStateException.class, () -> job.start(T0.plusSeconds(20)));
    assertThrows(IllegalStateException.class, () -> job.cancel("late", T0.plusSeconds(20)));
    assertEquals(ReindexJobStatus.COMPLETED, job.getStatus());
  }

  @Test
  void rejectsCrossTenantReindexNamespaceAndSupportsFailAndCancelPaths() {
    TenantIndexNamespace otherTenantNs = TenantIndexNamespace.forDocType(20L, "RESOURCE", 1L);
    assertThrows(IllegalStateException.class, () -> new ReindexJob("job-x", 10L, otherTenantNs, "RESOURCE"));

    TenantIndexNamespace ns = TenantIndexNamespace.forDocType(10L, "RESOURCE", 2L);
    ReindexJob cancelled = new ReindexJob("job-cancel", 10L, ns, "RESOURCE");
    cancelled.cancel("operator requested", T0);
    assertEquals(ReindexJobStatus.CANCELLED, cancelled.getStatus());

    ReindexJob failed = new ReindexJob("job-fail", 10L, ns, "RESOURCE");
    failed.start(T0);
    failed.fail("timeout", T0.plusSeconds(5));
    assertEquals(ReindexJobStatus.FAILED, failed.getStatus());
    assertEquals("timeout", failed.getErrorMessage());
  }

  private static JdbcDataSource newSearchSagaDataSource() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:search_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         InputStream ddlIn = ReindexJobAndSagaTest.class
             .getResourceAsStream("/db/extensions/V100__durable_saga_tables.sql")) {
      for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    return ds;
  }

  @Test
  void sagaRebuildsTenantNamespaceAtomicallyAndCountsStaleRejections() throws Exception {
    List<SearchDocumentRepository.SearchIndexDocument> store = new CopyOnWriteArrayList<>();
    store.add(new SearchDocumentRepository.SearchIndexDocument(
        10L, "RESOURCE", 1L, "Tower A", "office", "ACTIVE", "e1", 2L));
    store.add(new SearchDocumentRepository.SearchIndexDocument(
        10L, "RESOURCE", 1L, "Tower A STALE", "office", "ACTIVE", "e0", 1L));
    store.add(new SearchDocumentRepository.SearchIndexDocument(
        20L, "RESOURCE", 99L, "Other Tenant Tower", "secret", "ACTIVE", "e2", 5L));

    AtomicInteger searchReads = new AtomicInteger();
    SearchDocumentRepository fakeRepo = new SearchDocumentRepository() {
      @Override
      public void upsert(SearchIndexDocument document, boolean requireNewerVersion) {
        store.add(document);
      }

      @Override
      public List<SearchIndexDocument> search(long tenantId, String docType, String query, int limit) {
        searchReads.incrementAndGet();
        return store.stream()
            .filter(d -> d.tenantId() == tenantId)
            .filter(d -> docType == null || docType.equalsIgnoreCase(d.docType()))
            .limit(limit)
            .toList();
      }
    };

    JdbcDataSource ds = newSearchSagaDataSource();
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    JdbcSagaStore sagaStore = new JdbcSagaStore(new AtomicLong(8000L)::incrementAndGet, clock);
    DurableSagaExecutor executor = new DurableSagaExecutor(
        sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), clock);
    InMemorySearchIndexGateway gateway = new InMemorySearchIndexGateway();
    TenantReindexSaga saga = new TenantReindexSaga(fakeRepo, gateway, clock, ds, sagaStore, executor);

    ReindexJobDto result = saga.execute(new StartReindexCommand(10L, "RESOURCE", 1L, "admin"));
    assertEquals("COMPLETED", result.status());
    assertEquals("alop_search_t10_resource_v1", result.targetNamespace());
    assertEquals(1L, result.processedCount());
    assertEquals(1L, result.rejectedStaleCount());
    assertEquals(SagaStatus.COMPLETED, saga.findSaga(10L, "RESOURCE", 1L).orElseThrow().status());

    assertTrue(gateway.currentAliasTarget(10L, "RESOURCE").isPresent());
    assertFalse(gateway.currentAliasTarget(20L, "RESOURCE").isPresent());

    List<VersionedSearchDocument> found = gateway.searchCurrent(
        new SearchFilterSpecification(10L, "RESOURCE", "tower", null, null, 20));
    assertEquals(1, found.size());
    assertEquals("Tower A", found.get(0).title());
    assertEquals(2L, found.get(0).sourceVersion());

    assertTrue(gateway.searchCurrent(
        new SearchFilterSpecification(20L, "RESOURCE", "tower", null, null, 20)).isEmpty());

    // Crash during alias switch -> SagaRecoveryJob skips document re-indexing (step 1) and completes alias switch (step 2)
    int readsBeforeCrash = searchReads.get();
    AtomicInteger switchAttempts = new AtomicInteger();
    SearchIndexGateway flakySwitchGateway = new SearchIndexGateway() {
      @Override
      public boolean indexVersioned(TenantIndexNamespace namespace, VersionedSearchDocument document) {
        return gateway.indexVersioned(namespace, document);
      }

      @Override
      public void switchAlias(TenantIndexNamespace namespace) {
        if (switchAttempts.incrementAndGet() == 1) {
          throw new IllegalStateException("ES alias timeout");
        }
        gateway.switchAlias(namespace);
      }

      @Override
      public Optional<TenantIndexNamespace> currentAliasTarget(long tenantId, String docType) {
        return gateway.currentAliasTarget(tenantId, docType);
      }

      @Override
      public List<VersionedSearchDocument> searchCurrent(SearchFilterSpecification filter) {
        return gateway.searchCurrent(filter);
      }
    };
    TenantReindexSaga flakySaga = new TenantReindexSaga(fakeRepo, flakySwitchGateway, clock, ds, sagaStore, executor);
    ReindexJobDto failedOnce = flakySaga.execute(new StartReindexCommand(10L, "RESOURCE", 2L, "admin"));
    assertEquals("FAILED", failedOnce.status());
    assertEquals(SagaStatus.RETRY_WAIT, flakySaga.findSaga(10L, "RESOURCE", 2L).orElseThrow().status());
    assertEquals(readsBeforeCrash + 1, searchReads.get());

    try (Connection conn = ds.getConnection()) {
      SagaRecoveryJob job = new SagaRecoveryJob(
          sagaStore,
          new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
              Clock.fixed(T0.plusSeconds(30), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(flakySaga.recoveryDefinition()),
          SagaAlertSink.noop(),
          Clock.fixed(T0.plusSeconds(30), ZoneOffset.UTC),
          60);
      assertEquals(1, job.runOnce(conn, 10).driven());
    }
    assertEquals(readsBeforeCrash + 1, searchReads.get());
    assertEquals(SagaStatus.COMPLETED, flakySaga.findSaga(10L, "RESOURCE", 2L).orElseThrow().status());
    assertEquals("alop_search_t10_resource_v2",
        gateway.currentAliasTarget(10L, "RESOURCE").orElseThrow().name());
  }
}
