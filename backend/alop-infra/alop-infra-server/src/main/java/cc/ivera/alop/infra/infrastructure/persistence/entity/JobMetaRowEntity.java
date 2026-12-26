package cc.ivera.alop.infra.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** MyBatis persistence row entity for {@code job_meta}. */
public class JobMetaRowEntity {
  private Long id;
  private Long tenantId;
  private String jobName;
  private String cronExpression;
  private String ownerService;
  private String status;
  private LocalDateTime lastRunAt;
  private String lastRunStatus;
  private LocalDateTime nextRunAt;
  private Integer version;
  private LocalDateTime updatedAt;

  public JobMetaRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getJobName() { return jobName; }
  public void setJobName(String jobName) { this.jobName = jobName; }
  public String getCronExpression() { return cronExpression; }
  public void setCronExpression(String cronExpression) { this.cronExpression = cronExpression; }
  public String getOwnerService() { return ownerService; }
  public void setOwnerService(String ownerService) { this.ownerService = ownerService; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getLastRunAt() { return lastRunAt; }
  public void setLastRunAt(LocalDateTime lastRunAt) { this.lastRunAt = lastRunAt; }
  public String getLastRunStatus() { return lastRunStatus; }
  public void setLastRunStatus(String lastRunStatus) { this.lastRunStatus = lastRunStatus; }
  public LocalDateTime getNextRunAt() { return nextRunAt; }
  public void setNextRunAt(LocalDateTime nextRunAt) { this.nextRunAt = nextRunAt; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
