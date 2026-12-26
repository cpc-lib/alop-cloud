package cc.ivera.alop.notification.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code notification_rule} rows. */
public class NotificationRuleRowEntity {
  private Long id;
  private Long tenantId;
  private String ruleCode;
  private String businessEventType;
  private String category;
  private String recipientStrategy;
  private String channelJson;
  private String fallbackPolicy;
  private String quietHourPolicy;
  private Integer priority;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getRuleCode() { return ruleCode; }
  public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
  public String getBusinessEventType() { return businessEventType; }
  public void setBusinessEventType(String businessEventType) { this.businessEventType = businessEventType; }
  public String getCategory() { return category; }
  public void setCategory(String category) { this.category = category; }
  public String getRecipientStrategy() { return recipientStrategy; }
  public void setRecipientStrategy(String recipientStrategy) { this.recipientStrategy = recipientStrategy; }
  public String getChannelJson() { return channelJson; }
  public void setChannelJson(String channelJson) { this.channelJson = channelJson; }
  public String getFallbackPolicy() { return fallbackPolicy; }
  public void setFallbackPolicy(String fallbackPolicy) { this.fallbackPolicy = fallbackPolicy; }
  public String getQuietHourPolicy() { return quietHourPolicy; }
  public void setQuietHourPolicy(String quietHourPolicy) { this.quietHourPolicy = quietHourPolicy; }
  public Integer getPriority() { return priority; }
  public void setPriority(Integer priority) { this.priority = priority; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
