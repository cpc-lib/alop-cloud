package cc.ivera.alop.payment.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis persistence projection for {@code tenant_payment_merchant}. */
public class TenantPaymentMerchantRowEntity {
  private Long id;
  private Long tenantId;
  private String channel;
  private String merchantMode;
  private String merchantId;
  private String appId;
  private String credentialRef;
  private String certificateRef;
  private String status;
  private Integer priority;
  private LocalDateTime effectiveFrom;
  private LocalDateTime effectiveTo;
  private Long createdBy;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public String getMerchantMode() { return merchantMode; }
  public void setMerchantMode(String merchantMode) { this.merchantMode = merchantMode; }
  public String getMerchantId() { return merchantId; }
  public void setMerchantId(String merchantId) { this.merchantId = merchantId; }
  public String getAppId() { return appId; }
  public void setAppId(String appId) { this.appId = appId; }
  public String getCredentialRef() { return credentialRef; }
  public void setCredentialRef(String credentialRef) { this.credentialRef = credentialRef; }
  public String getCertificateRef() { return certificateRef; }
  public void setCertificateRef(String certificateRef) { this.certificateRef = certificateRef; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getPriority() { return priority; }
  public void setPriority(Integer priority) { this.priority = priority; }
  public LocalDateTime getEffectiveFrom() { return effectiveFrom; }
  public void setEffectiveFrom(LocalDateTime effectiveFrom) { this.effectiveFrom = effectiveFrom; }
  public LocalDateTime getEffectiveTo() { return effectiveTo; }
  public void setEffectiveTo(LocalDateTime effectiveTo) { this.effectiveTo = effectiveTo; }
  public Long getCreatedBy() { return createdBy; }
  public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
