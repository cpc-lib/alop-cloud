package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis persistence entity for {@code reconciliation_exception}. */
public class ReconciliationExceptionEntity {
  private Long id;
  private Long tenantId;
  private String exceptionNo;
  private String exceptionType;
  private String severity;
  private String businessType;
  private Long businessId;
  private String channelPayload;
  private String localPayload;
  private String status;
  private Long ownerUserId;
  private String resolutionType;
  private String resolutionReason;
  private Long resolvedBy;
  private LocalDateTime resolvedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getExceptionNo() { return exceptionNo; }
  public void setExceptionNo(String exceptionNo) { this.exceptionNo = exceptionNo; }
  public String getExceptionType() { return exceptionType; }
  public void setExceptionType(String exceptionType) { this.exceptionType = exceptionType; }
  public String getSeverity() { return severity; }
  public void setSeverity(String severity) { this.severity = severity; }
  public String getBusinessType() { return businessType; }
  public void setBusinessType(String businessType) { this.businessType = businessType; }
  public Long getBusinessId() { return businessId; }
  public void setBusinessId(Long businessId) { this.businessId = businessId; }
  public String getChannelPayload() { return channelPayload; }
  public void setChannelPayload(String channelPayload) { this.channelPayload = channelPayload; }
  public String getLocalPayload() { return localPayload; }
  public void setLocalPayload(String localPayload) { this.localPayload = localPayload; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getOwnerUserId() { return ownerUserId; }
  public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
  public String getResolutionType() { return resolutionType; }
  public void setResolutionType(String resolutionType) { this.resolutionType = resolutionType; }
  public String getResolutionReason() { return resolutionReason; }
  public void setResolutionReason(String resolutionReason) { this.resolutionReason = resolutionReason; }
  public Long getResolvedBy() { return resolvedBy; }
  public void setResolvedBy(Long resolvedBy) { this.resolvedBy = resolvedBy; }
  public LocalDateTime getResolvedAt() { return resolvedAt; }
  public void setResolvedAt(LocalDateTime resolvedAt) { this.resolvedAt = resolvedAt; }
}
