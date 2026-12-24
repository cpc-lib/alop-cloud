package com.company.alop.search.infrastructure.integration;

import com.company.alop.search.domain.model.TenantIndexNamespace;
import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.policy.MonotonicVersionPolicy;
import com.company.alop.search.domain.policy.TenantIsolationPolicy;
import com.company.alop.search.domain.specification.SearchFilterSpecification;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe in-memory {@link SearchIndexGateway} implementing tenant-isolated
 * namespaces, monotonic version rejection, and atomic alias swaps.
 */
public class InMemorySearchIndexGateway implements SearchIndexGateway {

  private final Map<String, Map<String, VersionedSearchDocument>> namespaces = new ConcurrentHashMap<>();
  private final Map<String, TenantIndexNamespace> aliases = new ConcurrentHashMap<>();

  @Override
  public boolean indexVersioned(TenantIndexNamespace namespace, VersionedSearchDocument document) {
    Objects.requireNonNull(namespace, "namespace must not be null");
    Objects.requireNonNull(document, "document must not be null");
    TenantIsolationPolicy.assertNamespaceBelongsToTenant(document.tenantId(), namespace);

    Map<String, VersionedSearchDocument> store =
        namespaces.computeIfAbsent(namespace.name(), ignored -> new ConcurrentHashMap<>());
    AtomicBoolean applied = new AtomicBoolean(false);
    store.compute(document.naturalKey(), (key, existing) -> {
      if (MonotonicVersionPolicy.canOverwrite(existing, document)) {
        applied.set(true);
        return document;
      }
      applied.set(false);
      return existing;
    });
    return applied.get();
  }

  @Override
  public void switchAlias(TenantIndexNamespace namespace) {
    Objects.requireNonNull(namespace, "namespace must not be null");
    namespaces.computeIfAbsent(namespace.name(), ignored -> new ConcurrentHashMap<>());
    aliases.put(namespace.aliasName(), namespace);
  }

  @Override
  public Optional<TenantIndexNamespace> currentAliasTarget(long tenantId, String docType) {
    TenantIndexNamespace probe = TenantIndexNamespace.forDocType(tenantId, docType, 0L);
    return Optional.ofNullable(aliases.get(probe.aliasName()));
  }

  @Override
  public List<VersionedSearchDocument> searchCurrent(SearchFilterSpecification spec) {
    Objects.requireNonNull(spec, "spec must not be null");
    TenantIndexNamespace active = currentAliasTarget(spec.tenantId(), spec.docType()).orElse(null);
    if (active == null) {
      return List.of();
    }
    Map<String, VersionedSearchDocument> store = namespaces.get(active.name());
    if (store == null || store.isEmpty()) {
      return List.of();
    }
    return store.values().stream()
        .filter(spec::matches)
        .limit(spec.limit())
        .toList();
  }
}
