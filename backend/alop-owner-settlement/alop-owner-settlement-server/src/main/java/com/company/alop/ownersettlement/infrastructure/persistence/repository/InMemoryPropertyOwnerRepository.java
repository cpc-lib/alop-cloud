package com.company.alop.ownersettlement.infrastructure.persistence.repository;

import com.company.alop.ownersettlement.domain.owner.PropertyOwner;
import com.company.alop.ownersettlement.domain.repository.PropertyOwnerRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Tenant-isolated in-memory repository for unit/contract testing and adapter prototyping. */
public final class InMemoryPropertyOwnerRepository implements PropertyOwnerRepository {

  private final Map<String, PropertyOwner> store = new ConcurrentHashMap<>();

  @Override
  public PropertyOwner save(PropertyOwner owner) {
    store.put(key(owner.tenantId(), owner.id()), owner);
    return owner;
  }

  @Override
  public Optional<PropertyOwner> findById(long tenantId, long ownerId) {
    return Optional.ofNullable(store.get(key(tenantId, ownerId)));
  }

  @Override
  public Optional<PropertyOwner> findByOwnerNo(long tenantId, String ownerNo) {
    return store.values().stream()
        .filter(o -> o.tenantId() == tenantId && o.ownerNo().equals(ownerNo))
        .findFirst();
  }

  @Override
  public List<PropertyOwner> findByTenant(long tenantId) {
    return store.values().stream().filter(o -> o.tenantId() == tenantId).toList();
  }

  private static String key(long tenantId, long id) {
    return tenantId + ":" + id;
  }
}
