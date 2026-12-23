package com.company.alop.asset.domain.space;

public record Space(
    long id, long tenantId, long assetId, Long parentId, String code, String name, String type, int level) {
  public Space {
    if (id <= 0 || tenantId <= 0 || assetId <= 0 || level <= 0) {
      throw new IllegalArgumentException("space identifiers and level must be positive");
    }
    if (code == null || code.isBlank() || name == null || name.isBlank() || type == null || type.isBlank()) {
      throw new IllegalArgumentException("space code, name and type are required");
    }
    code = code.trim(); name = name.trim(); type = type.trim();
  }

  public boolean acceptsParent(Space parent) {
    return parent != null && parent.tenantId == tenantId && parent.assetId == assetId && parent.level < level;
  }
}
