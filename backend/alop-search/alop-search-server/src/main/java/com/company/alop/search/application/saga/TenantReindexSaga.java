package com.company.alop.search.application.saga;

import com.company.alop.search.api.dto.ReindexJobDto;
import com.company.alop.search.application.assembler.SearchDocumentAssembler;
import com.company.alop.search.application.command.StartReindexCommand;
import com.company.alop.search.domain.model.TenantIndexNamespace;
import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.policy.TenantIsolationPolicy;
import com.company.alop.search.domain.reindex.ReindexJob;
import com.company.alop.search.domain.repository.SearchDocumentRepository;
import com.company.alop.search.infrastructure.integration.SearchIndexGateway;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Saga orchestrating a tenant-isolated versioned search index rebuild into a new
 * generation namespace, followed by an atomic alias switch. Avoids direct MySQL +
 * Elasticsearch dual writes by replaying versioned projection snapshots only.
 */
public class TenantReindexSaga {

  public static final int DEFAULT_REINDEX_LIMIT = 500;

  private final SearchDocumentRepository sourceRepository;
  private final SearchIndexGateway indexGateway;
  private final Clock clock;

  public TenantReindexSaga(
      SearchDocumentRepository sourceRepository,
      SearchIndexGateway indexGateway,
      Clock clock) {
    this.sourceRepository = Objects.requireNonNull(sourceRepository, "sourceRepository must not be null");
    this.indexGateway = Objects.requireNonNull(indexGateway, "indexGateway must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public ReindexJobDto execute(StartReindexCommand command) {
    Objects.requireNonNull(command, "command must not be null");
    TenantIndexNamespace namespace = TenantIndexNamespace.forDocType(
        command.tenantId(), command.docType(), command.targetGeneration());
    String jobId = "reindex-" + UUID.randomUUID();
    ReindexJob job = new ReindexJob(jobId, command.tenantId(), namespace, command.docType());
    job.start(clock.instant());

    try {
      List<VersionedSearchDocument> snapshot = sourceRepository
          .search(command.tenantId(), command.docType(), null, DEFAULT_REINDEX_LIMIT)
          .stream()
          .map(SearchDocumentAssembler::toDomain)
          .toList();

      long applied = 0L;
      long staleRejected = 0L;
      for (VersionedSearchDocument doc : snapshot) {
        TenantIsolationPolicy.assertDocumentBelongsToTenant(command.tenantId(), doc);
        boolean indexed = indexGateway.indexVersioned(namespace, doc);
        if (indexed) {
          applied++;
        } else {
          staleRejected++;
        }
      }
      job.recordProcessed(applied, staleRejected);
      job.beginSwitch();
      indexGateway.switchAlias(namespace);
      job.complete(clock.instant());
    } catch (RuntimeException ex) {
      job.fail(ex.getMessage(), clock.instant());
    }
    return SearchDocumentAssembler.toDto(job);
  }
}
