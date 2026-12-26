package cc.ivera.alop.operations.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed persistence entity for {@code hr_leave_request}. */
public class HrLeaveRequestEntity {

  private Long id;
  private Long tenantId;
  private String requestNo;
  private Long applicantUserId;
  private String leaveType;
  private LocalDateTime startTime;
  private LocalDateTime endTime;
  private BigDecimal days;
  private String reason;
  private Long attachmentFileId;
  private String status;
  private String workflowInstanceId;
  private Long approverId;
  private LocalDateTime approvedAt;
  private String rejectReason;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }

  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }

  public String getRequestNo() { return requestNo; }
  public void setRequestNo(String requestNo) { this.requestNo = requestNo; }

  public Long getApplicantUserId() { return applicantUserId; }
  public void setApplicantUserId(Long applicantUserId) { this.applicantUserId = applicantUserId; }

  public String getLeaveType() { return leaveType; }
  public void setLeaveType(String leaveType) { this.leaveType = leaveType; }

  public LocalDateTime getStartTime() { return startTime; }
  public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }

  public LocalDateTime getEndTime() { return endTime; }
  public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }

  public BigDecimal getDays() { return days; }
  public void setDays(BigDecimal days) { this.days = days; }

  public String getReason() { return reason; }
  public void setReason(String reason) { this.reason = reason; }

  public Long getAttachmentFileId() { return attachmentFileId; }
  public void setAttachmentFileId(Long attachmentFileId) { this.attachmentFileId = attachmentFileId; }

  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }

  public String getWorkflowInstanceId() { return workflowInstanceId; }
  public void setWorkflowInstanceId(String workflowInstanceId) { this.workflowInstanceId = workflowInstanceId; }

  public Long getApproverId() { return approverId; }
  public void setApproverId(Long approverId) { this.approverId = approverId; }

  public LocalDateTime getApprovedAt() { return approvedAt; }
  public void setApprovedAt(LocalDateTime approvedAt) { this.approvedAt = approvedAt; }

  public String getRejectReason() { return rejectReason; }
  public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }

  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }

  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
