package com.company.alop.search.infrastructure.integration;

import com.company.alop.search.domain.model.TenantIndexNamespace;
import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.specification.SearchFilterSpecification;
import java.util.List;
import java.util.Optional;

/**
 * Infrastructure port for an external search read-model backend (e.g., Elasticsearch/OpenSearch)
 * using versioned tenant-namespaced indexes and atomic alias switching.
 * Never performs dual writes with the primary relational database.
 */
public interface SearchIndexGateway {

  /**
   * Indexes a document into {@code namespace} only if its {@code sourceVersion} is greater than
   * or equal to any existing document with the same natural key in that namespace.
   *
   * @return {@code true} if written, {@code false} if rejected as stale
   */
  boolean indexVersioned(TenantIndexNamespace namespace, VersionedSearchDocument document);

  /**
   * Atomically switches the tenant's read alias to point to {@code namespace}.
   */
  void switchAlias(TenantIndexNamespace namespace);

  Optional<TenantIndexNamespace> currentAliasTarget(long tenantId, String docType);

  List<VersionedSearchDocument> searchCurrent(SearchFilterSpecification spec);
}
