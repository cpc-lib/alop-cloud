package com.company.alop.search.domain.repository;

import java.util.List;

/**
 * Pure domain repository contract for tenant-isolated search projection documents.
 */
public interface SearchDocumentRepository {

  record SearchIndexDocument(
      long tenantId,
      String docType,
      long docId,
      String title,
      String keywords,
      String status,
      String sourceEventId,
      long sourceVersion) {}

  void upsert(SearchIndexDocument document, boolean requireNewerVersion);

  List<SearchIndexDocument> search(long tenantId, String docType, String query, int limit);
}
