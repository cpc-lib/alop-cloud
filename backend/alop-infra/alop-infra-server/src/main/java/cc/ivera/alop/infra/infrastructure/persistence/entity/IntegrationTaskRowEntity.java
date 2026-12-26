package cc.ivera.alop.infra.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** MyBatis persistence row entity for {@code integration_task}. */
public class IntegrationTaskRowEntity {
  private Long id;
  private Long tenantId;
  private String taskType;
  private String businessRef;
  private String status;
  private Integer retryCount;
  private Integer maxRetries;
  private LocalDateTime nextRetryAt;
  private String lastErrorCode;
  private String lastErrorMessage;
  private Long ownerId;
  private String resolutionNote;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public IntegrationTaskRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getTaskType() { return taskType; }
  public void setTaskType(String taskType) { this.taskType = taskType; }
  public String getBusinessRef() { return businessRef; }
  public void setBusinessRef(String businessRef) { this.businessRef = businessRef; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getRetryCount() { return retryCount; }
  public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
  public Integer getMaxRetries() { return maxRetries; }
  public void setMaxRetries(Integer maxRetries) { this.maxRetries = maxRetries; }
  public LocalDateTime getNextRetryAt() { return nextRetryAt; }
  public void setNextRetryAt(LocalDateTime nextRetryAt) { this.nextRetryAt = nextRetryAt; }
  public String getLastErrorCode() { return lastErrorCode; }
  public void setLastErrorCode(String lastErrorCode) { this.lastErrorCode = lastErrorCode; }
  public String getLastErrorMessage() { return lastErrorMessage; }
  public void setLastErrorMessage(String lastErrorMessage) { this.lastErrorMessage = lastErrorMessage; }
  public Long getOwnerId() { return ownerId; }
  public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
  public String getResolutionNote() { return resolutionNote; }
  public void setResolutionNote(String resolutionNote) { this.resolutionNote = resolutionNote; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
