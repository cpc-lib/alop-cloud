package cc.ivera.alop.integration.infrastructure.persistence.entity;

/** MyBatis persistence row entity for {@code integration_task}. */
public class IntegrationTaskRowEntity {
  private Long id;
  private Long tenantId;
  private String taskType;
  private String businessType;
  private Long businessId;
  private String eventId;
  private String status;
  private Integer retryCount;
  private String lastErrorCode;
  private String lastErrorMessage;
  private Boolean manualRequired;

  public IntegrationTaskRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getTaskType() { return taskType; }
  public void setTaskType(String taskType) { this.taskType = taskType; }
  public String getBusinessType() { return businessType; }
  public void setBusinessType(String businessType) { this.businessType = businessType; }
  public Long getBusinessId() { return businessId; }
  public void setBusinessId(Long businessId) { this.businessId = businessId; }
  public String getEventId() { return eventId; }
  public void setEventId(String eventId) { this.eventId = eventId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getRetryCount() { return retryCount; }
  public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
  public String getLastErrorCode() { return lastErrorCode; }
  public void setLastErrorCode(String lastErrorCode) { this.lastErrorCode = lastErrorCode; }
  public String getLastErrorMessage() { return lastErrorMessage; }
  public void setLastErrorMessage(String lastErrorMessage) { this.lastErrorMessage = lastErrorMessage; }
  public Boolean getManualRequired() { return manualRequired; }
  public void setManualRequired(Boolean manualRequired) { this.manualRequired = manualRequired; }
}
