package com.company.alop.search.domain.policy;

import com.company.alop.search.domain.model.SearchErrorCode;
import com.company.alop.search.domain.model.TenantIndexNamespace;
import com.company.alop.search.domain.model.VersionedSearchDocument;

/**
 * Pure domain policy enforcing strict tenant isolation across search documents and namespaces.
 */
public final class TenantIsolationPolicy {

  private TenantIsolationPolicy() {}

  public static void assertTenantMatch(long expectedTenantId, long actualTenantId) {
    if (expectedTenantId <= 0 || actualTenantId <= 0) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_QUERY + ": tenantId must be positive");
    }
    if (expectedTenantId != actualTenantId) {
      throw new IllegalStateException(
          SearchErrorCode.TENANT_NAMESPACE_MISMATCH + ": expected tenant " + expectedTenantId
              + " but got " + actualTenantId);
    }
  }

  public static void assertDocumentBelongsToTenant(long expectedTenantId, VersionedSearchDocument document) {
    if (document == null) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_DOCUMENT + ": document must not be null");
    }
    assertTenantMatch(expectedTenantId, document.tenantId());
  }

  public static void assertNamespaceBelongsToTenant(long expectedTenantId, TenantIndexNamespace namespace) {
    if (namespace == null) {
      throw new IllegalArgumentException(SearchErrorCode.TENANT_NAMESPACE_MISMATCH + ": namespace must not be null");
    }
    if (!namespace.belongsToTenant(expectedTenantId)) {
      throw new IllegalStateException(
          SearchErrorCode.TENANT_NAMESPACE_MISMATCH + ": namespace " + namespace.name()
              + " does not belong to tenant " + expectedTenantId);
    }
  }
}
