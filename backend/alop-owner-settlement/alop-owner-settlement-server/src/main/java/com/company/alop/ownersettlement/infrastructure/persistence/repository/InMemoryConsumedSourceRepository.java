package com.company.alop.ownersettlement.infrastructure.persistence.repository;

import com.company.alop.ownersettlement.domain.eligibility.SourceEligibilityGuard;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import com.company.alop.ownersettlement.domain.repository.ConsumedSourceRepository;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public final class InMemoryConsumedSourceRepository implements ConsumedSourceRepository {

  private final Map<String, Long> reserved = new ConcurrentHashMap<>();

  @Override
  public boolean isConsumed(long tenantId, long ownerId, SourceReference source) {
    return reserved.containsKey(SourceEligibilityGuard.key(tenantId, ownerId, source));
  }

  @Override
  public boolean tryReserve(long tenantId, long ownerId, SourceReference source, long batchId) {
    return reserved.putIfAbsent(SourceEligibilityGuard.key(tenantId, ownerId, source), batchId) == null;
  }

  @Override
  public Set<String> findConsumedKeys(long tenantId, long ownerId) {
    String prefix = tenantId + ":" + ownerId + ":";
    return reserved.keySet().stream()
        .filter(k -> k.startsWith(prefix))
        .collect(Collectors.toSet());
  }
}
