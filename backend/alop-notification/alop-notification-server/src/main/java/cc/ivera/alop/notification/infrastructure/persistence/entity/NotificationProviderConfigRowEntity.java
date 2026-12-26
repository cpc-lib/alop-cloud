package cc.ivera.alop.notification.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code notification_provider_config} rows. */
public class NotificationProviderConfigRowEntity {
  private Long id;
  private Long tenantId;
  private String channel;
  private String providerMode;
  private String providerCode;
  private String senderIdentity;
  private String credentialRef;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public String getProviderMode() { return providerMode; }
  public void setProviderMode(String providerMode) { this.providerMode = providerMode; }
  public String getProviderCode() { return providerCode; }
  public void setProviderCode(String providerCode) { this.providerCode = providerCode; }
  public String getSenderIdentity() { return senderIdentity; }
  public void setSenderIdentity(String senderIdentity) { this.senderIdentity = senderIdentity; }
  public String getCredentialRef() { return credentialRef; }
  public void setCredentialRef(String credentialRef) { this.credentialRef = credentialRef; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
