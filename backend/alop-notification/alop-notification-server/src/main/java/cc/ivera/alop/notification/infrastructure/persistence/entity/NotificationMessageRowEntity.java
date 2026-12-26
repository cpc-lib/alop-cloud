package cc.ivera.alop.notification.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code notification_message} rows. */
public class NotificationMessageRowEntity {
  private Long id;
  private String messageNo;
  private String category;
  private String businessType;
  private Long businessId;
  private String ruleCode;
  private String status;
  private LocalDateTime createdAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getMessageNo() { return messageNo; }
  public void setMessageNo(String messageNo) { this.messageNo = messageNo; }
  public String getCategory() { return category; }
  public void setCategory(String category) { this.category = category; }
  public String getBusinessType() { return businessType; }
  public void setBusinessType(String businessType) { this.businessType = businessType; }
  public Long getBusinessId() { return businessId; }
  public void setBusinessId(Long businessId) { this.businessId = businessId; }
  public String getRuleCode() { return ruleCode; }
  public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
