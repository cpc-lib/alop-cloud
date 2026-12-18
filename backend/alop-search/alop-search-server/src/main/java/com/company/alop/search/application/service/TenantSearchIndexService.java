package com.company.alop.search.application.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tenant-isolated search projection index for resources, customers, and agreements.
 */
public class TenantSearchIndexService {

  public record SearchDocument(long tenantId, String docType, long docId, String title, String keywords) {}

  private final Map<String, SearchDocument> index = new ConcurrentHashMap<>();

  public void upsert(SearchDocument doc) {
    index.put(key(doc.tenantId(), doc.docType(), doc.docId()), doc);
  }

  public List<SearchDocument> search(long tenantId, String docType, String query) {
    String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    return index.values().stream()
        .filter(d -> d.tenantId() == tenantId)
        .filter(d -> docType == null || docType.isBlank() || docType.equals(d.docType()))
        .filter(d -> q.isEmpty()
            || (d.title() != null && d.title().toLowerCase(Locale.ROOT).contains(q))
            || (d.keywords() != null && d.keywords().toLowerCase(Locale.ROOT).contains(q)))
        .toList();
  }

  private static String key(long tenantId, String docType, long docId) {
    return tenantId + ":" + docType + ":" + docId;
  }
}
