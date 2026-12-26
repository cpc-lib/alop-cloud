package cc.ivera.alop.workflow.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** MyBatis persistence row entity for {@code workflow_task} (with optional joined instance fields). */
public class WorkflowTaskRowEntity {
  private Long id;
  private Long tenantId;
  private Long workflowInstanceId;
  private String processKey;
  private String businessType;
  private Long businessId;
  private String taskKey;
  private String taskName;
  private String assigneeRole;
  private Long assigneeId;
  private String status;
  private String decision;
  private String comment;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime completedAt;

  public WorkflowTaskRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getWorkflowInstanceId() { return workflowInstanceId; }
  public void setWorkflowInstanceId(Long workflowInstanceId) { this.workflowInstanceId = workflowInstanceId; }
  public String getProcessKey() { return processKey; }
  public void setProcessKey(String processKey) { this.processKey = processKey; }
  public String getBusinessType() { return businessType; }
  public void setBusinessType(String businessType) { this.businessType = businessType; }
  public Long getBusinessId() { return businessId; }
  public void setBusinessId(Long businessId) { this.businessId = businessId; }
  public String getTaskKey() { return taskKey; }
  public void setTaskKey(String taskKey) { this.taskKey = taskKey; }
  public String getTaskName() { return taskName; }
  public void setTaskName(String taskName) { this.taskName = taskName; }
  public String getAssigneeRole() { return assigneeRole; }
  public void setAssigneeRole(String assigneeRole) { this.assigneeRole = assigneeRole; }
  public Long getAssigneeId() { return assigneeId; }
  public void setAssigneeId(Long assigneeId) { this.assigneeId = assigneeId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getDecision() { return decision; }
  public void setDecision(String decision) { this.decision = decision; }
  public String getComment() { return comment; }
  public void setComment(String comment) { this.comment = comment; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getCompletedAt() { return completedAt; }
  public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
}
