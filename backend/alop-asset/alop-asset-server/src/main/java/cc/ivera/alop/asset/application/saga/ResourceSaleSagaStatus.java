package cc.ivera.alop.asset.application.saga;

public enum ResourceSaleSagaStatus {
  INITIATED,
  RESERVED,
  SOLD_CONFIRMED,
  COMPENSATED,
  FAILED
}
