package cc.ivera.alop.infra.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** MyBatis persistence row entity for {@code audit_log}. */
public class AuditLogRowEntity {
  private Long id;
  private Long tenantId;
  private Long actorId;
  private String category;
  private String action;
  private String resourceType;
  private String resourceId;
  private String beforeDigest;
  private String afterDigest;
  private String traceId;
  private Boolean immutable;
  private LocalDateTime occurredAt;

  public AuditLogRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getActorId() { return actorId; }
  public void setActorId(Long actorId) { this.actorId = actorId; }
  public String getCategory() { return category; }
  public void setCategory(String category) { this.category = category; }
  public String getAction() { return action; }
  public void setAction(String action) { this.action = action; }
  public String getResourceType() { return resourceType; }
  public void setResourceType(String resourceType) { this.resourceType = resourceType; }
  public String getResourceId() { return resourceId; }
  public void setResourceId(String resourceId) { this.resourceId = resourceId; }
  public String getBeforeDigest() { return beforeDigest; }
  public void setBeforeDigest(String beforeDigest) { this.beforeDigest = beforeDigest; }
  public String getAfterDigest() { return afterDigest; }
  public void setAfterDigest(String afterDigest) { this.afterDigest = afterDigest; }
  public String getTraceId() { return traceId; }
  public void setTraceId(String traceId) { this.traceId = traceId; }
  public Boolean getImmutable() { return immutable; }
  public void setImmutable(Boolean immutable) { this.immutable = immutable; }
  public LocalDateTime getOccurredAt() { return occurredAt; }
  public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
}
