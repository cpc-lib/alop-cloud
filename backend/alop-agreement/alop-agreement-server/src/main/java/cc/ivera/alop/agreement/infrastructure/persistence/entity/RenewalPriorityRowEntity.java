package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code renewal_priority}. */
public class RenewalPriorityRowEntity {
  private Long id;
  private Long tenantId;
  private Long agreementId;
  private Long customerId;
  private Long resourceUnitId;
  private LocalDateTime priorityStart;
  private LocalDateTime priorityEnd;
  private String priorityMode;
  private String status;
  private LocalDateTime decisionAt;
  private Long decisionBy;
  private String decisionReason;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public LocalDateTime getPriorityStart() { return priorityStart; }
  public void setPriorityStart(LocalDateTime priorityStart) { this.priorityStart = priorityStart; }
  public LocalDateTime getPriorityEnd() { return priorityEnd; }
  public void setPriorityEnd(LocalDateTime priorityEnd) { this.priorityEnd = priorityEnd; }
  public String getPriorityMode() { return priorityMode; }
  public void setPriorityMode(String priorityMode) { this.priorityMode = priorityMode; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getDecisionAt() { return decisionAt; }
  public void setDecisionAt(LocalDateTime decisionAt) { this.decisionAt = decisionAt; }
  public Long getDecisionBy() { return decisionBy; }
  public void setDecisionBy(Long decisionBy) { this.decisionBy = decisionBy; }
  public String getDecisionReason() { return decisionReason; }
  public void setDecisionReason(String decisionReason) { this.decisionReason = decisionReason; }
}
