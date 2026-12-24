package com.company.alop.search.application.assembler;

import com.company.alop.search.api.dto.ReindexJobDto;
import com.company.alop.search.api.dto.SearchDocumentDto;
import com.company.alop.search.application.command.UpsertSearchDocumentCommand;
import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.reindex.ReindexJob;
import com.company.alop.search.domain.repository.SearchDocumentRepository.SearchIndexDocument;
import com.company.alop.search.domain.service.SearchDocumentNormalizer;

/**
 * Application assembler converting between API DTOs, commands, domain models, and repository records.
 */
public final class SearchDocumentAssembler {

  private SearchDocumentAssembler() {}

  public static VersionedSearchDocument toDomain(SearchIndexDocument indexDoc) {
    if (indexDoc == null) {
      return null;
    }
    return SearchDocumentNormalizer.normalize(new VersionedSearchDocument(
        indexDoc.tenantId(),
        indexDoc.docType(),
        indexDoc.docId(),
        indexDoc.title(),
        indexDoc.keywords(),
        indexDoc.status(),
        indexDoc.sourceEventId(),
        indexDoc.sourceVersion()));
  }

  public static VersionedSearchDocument toDomain(UpsertSearchDocumentCommand command) {
    if (command == null) {
      return null;
    }
    return SearchDocumentNormalizer.normalize(new VersionedSearchDocument(
        command.tenantId(),
        command.docType(),
        command.docId(),
        command.title(),
        command.keywords(),
        command.status(),
        command.sourceEventId(),
        command.sourceVersion()));
  }

  public static SearchIndexDocument toIndexDocument(VersionedSearchDocument doc) {
    if (doc == null) {
      return null;
    }
    return new SearchIndexDocument(
        doc.tenantId(),
        doc.docType(),
        doc.docId(),
        doc.title(),
        doc.keywords(),
        doc.status(),
        doc.sourceEventId(),
        doc.sourceVersion());
  }

  public static SearchDocumentDto toDto(VersionedSearchDocument doc) {
    if (doc == null) {
      return null;
    }
    return new SearchDocumentDto(
        doc.tenantId(),
        doc.docType(),
        doc.docId(),
        doc.title(),
        doc.keywords(),
        doc.status(),
        doc.sourceEventId(),
        doc.sourceVersion());
  }

  public static SearchDocumentDto toDto(SearchIndexDocument doc) {
    return doc == null ? null : toDto(toDomain(doc));
  }

  public static ReindexJobDto toDto(ReindexJob job) {
    if (job == null) {
      return null;
    }
    return new ReindexJobDto(
        job.getJobId(),
        job.getTenantId(),
        job.getTargetNamespace().name(),
        job.getDocType(),
        job.getStatus().name(),
        job.getProcessedCount(),
        job.getRejectedStaleCount(),
        job.getErrorMessage(),
        job.getStartedAt(),
        job.getCompletedAt());
  }
}
