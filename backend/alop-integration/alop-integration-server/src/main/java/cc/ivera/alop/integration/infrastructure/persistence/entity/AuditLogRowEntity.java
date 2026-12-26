package cc.ivera.alop.integration.infrastructure.persistence.entity;

/** MyBatis persistence row entity for {@code audit_log}. */
public class AuditLogRowEntity {
  private Long id;
  private Long tenantId;
  private Long operatorId;
  private String businessType;
  private Long businessId;
  private String action;
  private String reason;
  private String traceId;

  public AuditLogRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getOperatorId() { return operatorId; }
  public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }
  public String getBusinessType() { return businessType; }
  public void setBusinessType(String businessType) { this.businessType = businessType; }
  public Long getBusinessId() { return businessId; }
  public void setBusinessId(Long businessId) { this.businessId = businessId; }
  public String getAction() { return action; }
  public void setAction(String action) { this.action = action; }
  public String getReason() { return reason; }
  public void setReason(String reason) { this.reason = reason; }
  public String getTraceId() { return traceId; }
  public void setTraceId(String traceId) { this.traceId = traceId; }
}
