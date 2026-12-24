package com.company.alop.search.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.search.domain.agreementindex.AgreementSearchDocument;
import com.company.alop.search.domain.customerindex.CustomerSearchDocument;
import com.company.alop.search.domain.listingindex.ListingSearchDocument;
import com.company.alop.search.domain.model.TenantIndexNamespace;
import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.policy.MonotonicVersionPolicy;
import com.company.alop.search.domain.policy.TenantIsolationPolicy;
import com.company.alop.search.domain.resourceindex.ResourceSearchDocument;
import com.company.alop.search.domain.service.KeywordTokenizer;
import com.company.alop.search.domain.service.SearchDocumentNormalizer;
import com.company.alop.search.domain.specification.SearchFilterSpecification;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VersionedSearchDocumentAndPolicyTest {

  @Test
  void enforcesMonotonicVersionAndRejectsStaleUpdates() {
    VersionedSearchDocument v5 = new VersionedSearchDocument(
        10L, "agreement", 101L, "AG-101", "active", "active", "evt-5", 5L);
    VersionedSearchDocument v4Stale = new VersionedSearchDocument(
        10L, "AGREEMENT", 101L, "AG-101-OLD", "closed", "CLOSED", "evt-4", 4L);
    VersionedSearchDocument v5Same = new VersionedSearchDocument(
        10L, "AGREEMENT", 101L, "AG-101-REFRESH", "active", "ACTIVE", "evt-5b", 5L);
    VersionedSearchDocument v6Newer = new VersionedSearchDocument(
        10L, "AGREEMENT", 101L, "AG-101-CLOSED", "closed", "CLOSED", "evt-6", 6L);

    assertTrue(v5.canApplyOver(null));
    assertFalse(v4Stale.canApplyOver(v5));
    assertTrue(v5Same.canApplyOver(v5));
    assertTrue(v6Newer.canApplyOver(v5));

    assertFalse(MonotonicVersionPolicy.canOverwrite(v5, v4Stale));
    assertTrue(MonotonicVersionPolicy.canOverwrite(v5, v6Newer));
    assertTrue(MonotonicVersionPolicy.isStrictlyNewer(5L, 6L));
    assertFalse(MonotonicVersionPolicy.isStrictlyNewer(5L, 5L));
    assertThrows(IllegalStateException.class, () -> MonotonicVersionPolicy.assertMonotonic(5L, 4L));
    assertThrows(IllegalStateException.class, () -> v5.withStatus("CLOSED", "evt-4", 4L));
  }

  @Test
  void enforcesStrictTenantIsolationAcrossDocumentsAndNamespaces() {
    TenantIndexNamespace t10 = TenantIndexNamespace.forDocType(10L, "RESOURCE", 2L);
    assertEquals("alop_search_t10_resource_v2", t10.name());
    assertEquals("alop_search_t10_resource_current", t10.aliasName());
    assertEquals("alop_search_t10_resource_v3", t10.nextGeneration().name());
    assertTrue(t10.belongsToTenant(10L));
    assertFalse(t10.belongsToTenant(20L));

    TenantIndexNamespace parsed = TenantIndexNamespace.parse("alop_search_t42_agreement_v7");
    assertEquals(42L, parsed.tenantId());
    assertEquals("agreement", parsed.docType());
    assertEquals(7L, parsed.generation());

    assertThrows(IllegalArgumentException.class, () -> TenantIndexNamespace.parse("invalid_ns"));

    VersionedSearchDocument docT10 = new VersionedSearchDocument(10L, "RESOURCE", 1L, "Unit A", "kw", "ACTIVE", "e1", 1L);
    VersionedSearchDocument docT20 = new VersionedSearchDocument(20L, "RESOURCE", 1L, "Unit A", "kw", "ACTIVE", "e2", 2L);

    assertThrows(IllegalStateException.class, () -> docT20.canApplyOver(docT10));
    assertThrows(IllegalStateException.class, () -> TenantIsolationPolicy.assertDocumentBelongsToTenant(10L, docT20));
    assertThrows(IllegalStateException.class, () -> TenantIsolationPolicy.assertNamespaceBelongsToTenant(20L, t10));
  }

  @Test
  void matchesFilterSpecificationAndEscapesLikeWildcards() {
    VersionedSearchDocument doc = new VersionedSearchDocument(
        10L, "RESOURCE", 1L, "Tower A 100%_VIP", "office   shanghai", "SOLD", "e1", 3L);
    VersionedSearchDocument normalized = SearchDocumentNormalizer.normalize(doc);
    assertEquals("office shanghai", normalized.keywords());

    SearchFilterSpecification spec = new SearchFilterSpecification(10L, "resource", "100%_vip", "sold", 3L, 999);
    assertEquals(SearchFilterSpecification.MAX_LIMIT, spec.limit());
    assertEquals("%100\\%\\_vip%", spec.normalizedLikePattern());
    assertTrue(spec.matches(normalized));

    SearchFilterSpecification wrongTenant = new SearchFilterSpecification(20L, "resource", "100%_vip", "sold", 3L, 10);
    assertFalse(wrongTenant.matches(normalized));
    SearchFilterSpecification higherVersion = new SearchFilterSpecification(10L, "resource", null, null, 4L, 10);
    assertFalse(higherVersion.matches(normalized));
  }

  @Test
  void buildsDomainSpecificSearchDocumentsAndTokenizesKeywords() {
    VersionedSearchDocument ag = new AgreementSearchDocument(
        10L, 201L, "AG-2026-201", 301L, "CLOSED", "NORMAL_EXPIRY", "evt-ag", 3L).toSearchDocument();
    assertEquals("AGREEMENT", ag.docType());
    assertTrue(ag.keywords().contains("customer:301"));

    VersionedSearchDocument cust = new CustomerSearchDocument(
        10L, 301L, "CUST-301", "Acme Corp", "ENTERPRISE", "ACTIVE", "evt-c", 2L).toSearchDocument();
    assertEquals("CUSTOMER", cust.docType());
    assertTrue(cust.title().contains("Acme Corp"));

    VersionedSearchDocument listing = new ListingSearchDocument(
        10L, 401L, "LST-401", 501L, "Downtown Loft", "ACTIVE", "evt-l", 1L).toSearchDocument();
    assertEquals("LISTING", listing.docType());
    assertTrue(listing.keywords().contains("asset:501"));

    VersionedSearchDocument res = new ResourceSearchDocument(
        10L, 801L, 701L, "AST-A1", "LST-801", 901L, "SOLD", "evt-r", 4L).toSearchDocument();
    assertEquals("RESOURCE", res.docType());
    assertTrue(res.keywords().contains("buyer:901"));

    assertEquals(Set.of("alpha", "beta", "gamma"), KeywordTokenizer.tokenize("Alpha, beta; GAMMA  alpha"));
    assertEquals("a b c", KeywordTokenizer.joinKeywords("a b", "b c", "  "));
  }
}
