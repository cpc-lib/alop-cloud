package cc.ivera.alop.notification.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code notification_recipient_preference} rows. */
public class NotificationPreferenceRowEntity {
  private Boolean marketingEmailEnabled;
  private Boolean marketingSmsEnabled;
  private Boolean transactionalEmailEnabled;
  private Boolean transactionalSmsEnabled;
  private String preferredChannel;
  private Integer version;

  public Boolean getMarketingEmailEnabled() { return marketingEmailEnabled; }
  public void setMarketingEmailEnabled(Boolean marketingEmailEnabled) { this.marketingEmailEnabled = marketingEmailEnabled; }
  public Boolean getMarketingSmsEnabled() { return marketingSmsEnabled; }
  public void setMarketingSmsEnabled(Boolean marketingSmsEnabled) { this.marketingSmsEnabled = marketingSmsEnabled; }
  public Boolean getTransactionalEmailEnabled() { return transactionalEmailEnabled; }
  public void setTransactionalEmailEnabled(Boolean transactionalEmailEnabled) { this.transactionalEmailEnabled = transactionalEmailEnabled; }
  public Boolean getTransactionalSmsEnabled() { return transactionalSmsEnabled; }
  public void setTransactionalSmsEnabled(Boolean transactionalSmsEnabled) { this.transactionalSmsEnabled = transactionalSmsEnabled; }
  public String getPreferredChannel() { return preferredChannel; }
  public void setPreferredChannel(String preferredChannel) { this.preferredChannel = preferredChannel; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
