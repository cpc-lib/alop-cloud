package com.company.alop.search.application.service;

import com.company.alop.search.domain.repository.SearchDocumentRepository;
import com.company.alop.search.domain.repository.SearchDocumentRepository.SearchIndexDocument;
import java.util.List;
import java.util.Objects;

/**
 * Tenant-isolated persistent search projection service backed by {@link SearchDocumentRepository}.
 */
public class TenantSearchIndexService {

  public static final int DEFAULT_SEARCH_LIMIT = 200;

  public record SearchDocument(long tenantId, String docType, long docId, String title, String keywords) {}

  private final SearchDocumentRepository repository;

  public TenantSearchIndexService(SearchDocumentRepository repository) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
  }

  public void upsert(SearchDocument doc) {
    Objects.requireNonNull(doc, "doc must not be null");
    repository.upsert(
        new SearchIndexDocument(
            doc.tenantId(), doc.docType(), doc.docId(), doc.title(), doc.keywords(), "ACTIVE", null, 0L),
        false);
  }

  public List<SearchDocument> search(long tenantId, String docType, String query) {
    return repository.search(tenantId, docType, query, DEFAULT_SEARCH_LIMIT).stream()
        .map(d -> new SearchDocument(d.tenantId(), d.docType(), d.docId(), d.title(), d.keywords()))
        .toList();
  }
}
