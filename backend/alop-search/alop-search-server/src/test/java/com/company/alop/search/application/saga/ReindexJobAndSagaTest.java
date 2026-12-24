package com.company.alop.search.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.search.api.dto.ReindexJobDto;
import com.company.alop.search.api.enums.ReindexJobStatus;
import com.company.alop.search.application.command.StartReindexCommand;
import com.company.alop.search.domain.model.TenantIndexNamespace;
import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.reindex.ReindexJob;
import com.company.alop.search.domain.repository.SearchDocumentRepository;
import com.company.alop.search.domain.specification.SearchFilterSpecification;
import com.company.alop.search.infrastructure.integration.InMemorySearchIndexGateway;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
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

  @Test
  void sagaRebuildsTenantNamespaceAtomicallyAndCountsStaleRejections() {
    List<SearchDocumentRepository.SearchIndexDocument> store = new CopyOnWriteArrayList<>();
    store.add(new SearchDocumentRepository.SearchIndexDocument(
        10L, "RESOURCE", 1L, "Tower A", "office", "ACTIVE", "e1", 2L));
    store.add(new SearchDocumentRepository.SearchIndexDocument(
        10L, "RESOURCE", 1L, "Tower A STALE", "office", "ACTIVE", "e0", 1L));
    store.add(new SearchDocumentRepository.SearchIndexDocument(
        20L, "RESOURCE", 99L, "Other Tenant Tower", "secret", "ACTIVE", "e2", 5L));

    SearchDocumentRepository fakeRepo = new SearchDocumentRepository() {
      @Override
      public void upsert(SearchIndexDocument document, boolean requireNewerVersion) {
        store.add(document);
      }

      @Override
      public List<SearchIndexDocument> search(long tenantId, String docType, String query, int limit) {
        return store.stream()
            .filter(d -> d.tenantId() == tenantId)
            .filter(d -> docType == null || docType.equalsIgnoreCase(d.docType()))
            .limit(limit)
            .toList();
      }
    };

    InMemorySearchIndexGateway gateway = new InMemorySearchIndexGateway();
    TenantReindexSaga saga = new TenantReindexSaga(fakeRepo, gateway, Clock.fixed(T0, ZoneOffset.UTC));

    ReindexJobDto result = saga.execute(new StartReindexCommand(10L, "RESOURCE", 1L, "admin"));
    assertEquals("COMPLETED", result.status());
    assertEquals("alop_search_t10_resource_v1", result.targetNamespace());
    assertEquals(1L, result.processedCount());
    assertEquals(1L, result.rejectedStaleCount());

    assertTrue(gateway.currentAliasTarget(10L, "RESOURCE").isPresent());
    assertFalse(gateway.currentAliasTarget(20L, "RESOURCE").isPresent());

    List<VersionedSearchDocument> found = gateway.searchCurrent(
        new SearchFilterSpecification(10L, "RESOURCE", "tower", null, null, 20));
    assertEquals(1, found.size());
    assertEquals("Tower A", found.get(0).title());
    assertEquals(2L, found.get(0).sourceVersion());

    assertTrue(gateway.searchCurrent(
        new SearchFilterSpecification(20L, "RESOURCE", "tower", null, null, 20)).isEmpty());
  }
}
