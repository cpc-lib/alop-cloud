package cc.ivera.alop.workflow.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** MyBatis persistence row entity for {@code workflow_instance}. */
public class WorkflowInstanceRowEntity {
  private Long id;
  private Long tenantId;
  private String instanceId;
  private String processKey;
  private Integer processVersion;
  private String businessType;
  private Long businessId;
  private Long starterId;
  private String status;
  private String variablesJson;
  private Integer version;
  private LocalDateTime startedAt;
  private LocalDateTime completedAt;

  public WorkflowInstanceRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getInstanceId() { return instanceId; }
  public void setInstanceId(String instanceId) { this.instanceId = instanceId; }
  public String getProcessKey() { return processKey; }
  public void setProcessKey(String processKey) { this.processKey = processKey; }
  public Integer getProcessVersion() { return processVersion; }
  public void setProcessVersion(Integer processVersion) { this.processVersion = processVersion; }
  public String getBusinessType() { return businessType; }
  public void setBusinessType(String businessType) { this.businessType = businessType; }
  public Long getBusinessId() { return businessId; }
  public void setBusinessId(Long businessId) { this.businessId = businessId; }
  public Long getStarterId() { return starterId; }
  public void setStarterId(Long starterId) { this.starterId = starterId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getVariablesJson() { return variablesJson; }
  public void setVariablesJson(String variablesJson) { this.variablesJson = variablesJson; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getStartedAt() { return startedAt; }
  public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
  public LocalDateTime getCompletedAt() { return completedAt; }
  public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
}
