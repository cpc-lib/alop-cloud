package com.company.alop.asset.domain.conflictgroup;

import java.util.LinkedHashSet;
import java.util.Set;

public final class ResourceConflictGroup {
  private final long id;
  private final long tenantId;
  private final String code;
  private final Set<Long> members = new LinkedHashSet<>();

  public ResourceConflictGroup(long id, long tenantId, String code) {
    if (id <= 0 || tenantId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (code == null || code.isBlank()) throw new IllegalArgumentException("code must not be blank");
    this.id = id; this.tenantId = tenantId; this.code = code.trim();
  }

  public void addMember(long resourceUnitId) {
    if (resourceUnitId <= 0) throw new IllegalArgumentException("resourceUnitId must be positive");
    members.add(resourceUnitId);
  }

  public Set<Long> conflictScope(long resourceUnitId) {
    if (!members.contains(resourceUnitId)) return Set.of(resourceUnitId);
    return Set.copyOf(members);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String code() { return code; }
  public Set<Long> members() { return Set.copyOf(members); }
}
