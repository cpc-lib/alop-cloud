package cc.ivera.alop.notification.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code notification_delivery} rows. */
public class NotificationDeliveryRowEntity {
  private Long id;
  private Long tenantId;
  private Long notificationMessageId;
  private String channel;
  private String templateCode;
  private Integer templateVersion;
  private String providerCode;
  private String providerMessageId;
  private String status;
  private Integer retryCount;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getNotificationMessageId() { return notificationMessageId; }
  public void setNotificationMessageId(Long notificationMessageId) { this.notificationMessageId = notificationMessageId; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public String getTemplateCode() { return templateCode; }
  public void setTemplateCode(String templateCode) { this.templateCode = templateCode; }
  public Integer getTemplateVersion() { return templateVersion; }
  public void setTemplateVersion(Integer templateVersion) { this.templateVersion = templateVersion; }
  public String getProviderCode() { return providerCode; }
  public void setProviderCode(String providerCode) { this.providerCode = providerCode; }
  public String getProviderMessageId() { return providerMessageId; }
  public void setProviderMessageId(String providerMessageId) { this.providerMessageId = providerMessageId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getRetryCount() { return retryCount; }
  public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
