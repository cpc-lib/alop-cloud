package com.company.alop.search.infrastructure.persistence.converter;

import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.repository.SearchDocumentRepository.SearchIndexDocument;
import com.company.alop.search.domain.service.SearchDocumentNormalizer;
import com.company.alop.search.infrastructure.persistence.entity.SearchDocumentEntity;
import java.time.LocalDateTime;

/**
 * Bidirectional converter between MyBatis-Plus {@link SearchDocumentEntity} and domain models.
 */
public final class SearchDocumentEntityConverter {

  private SearchDocumentEntityConverter() {}

  public static VersionedSearchDocument toDomain(SearchDocumentEntity entity) {
    if (entity == null) {
      return null;
    }
    return SearchDocumentNormalizer.normalize(new VersionedSearchDocument(
        entity.getTenantId() == null ? 0L : entity.getTenantId(),
        entity.getDocType(),
        entity.getDocId() == null ? 0L : entity.getDocId(),
        entity.getTitle(),
        entity.getKeywords(),
        entity.getStatus(),
        entity.getSourceEventId(),
        entity.getSourceVersion() == null ? 0L : entity.getSourceVersion()));
  }

  public static SearchIndexDocument toIndexDocument(SearchDocumentEntity entity) {
    if (entity == null) {
      return null;
    }
    return new SearchIndexDocument(
        entity.getTenantId() == null ? 0L : entity.getTenantId(),
        entity.getDocType(),
        entity.getDocId() == null ? 0L : entity.getDocId(),
        entity.getTitle(),
        entity.getKeywords(),
        entity.getStatus(),
        entity.getSourceEventId(),
        entity.getSourceVersion() == null ? 0L : entity.getSourceVersion());
  }

  public static SearchDocumentEntity toEntity(long id, VersionedSearchDocument doc, LocalDateTime updatedAt) {
    if (doc == null) {
      return null;
    }
    VersionedSearchDocument normalized = SearchDocumentNormalizer.normalize(doc);
    SearchDocumentEntity entity = new SearchDocumentEntity();
    entity.setId(id);
    entity.setTenantId(normalized.tenantId());
    entity.setDocType(normalized.docType());
    entity.setDocId(normalized.docId());
    entity.setTitle(normalized.title());
    entity.setKeywords(normalized.keywords());
    entity.setStatus(normalized.status());
    entity.setSourceEventId(normalized.sourceEventId());
    entity.setSourceVersion(normalized.sourceVersion());
    entity.setUpdatedAt(updatedAt);
    return entity;
  }

  public static SearchDocumentEntity toEntity(long id, SearchIndexDocument doc, LocalDateTime updatedAt) {
    if (doc == null) {
      return null;
    }
    return toEntity(
        id,
        new VersionedSearchDocument(
            doc.tenantId(),
            doc.docType(),
            doc.docId(),
            doc.title(),
            doc.keywords(),
            doc.status(),
            doc.sourceEventId(),
            doc.sourceVersion()),
        updatedAt);
  }
}
