package cc.ivera.alop.integration.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** MyBatis persistence row entity for {@code integration_webhook_endpoint}. */
public class WebhookEndpointRowEntity {
  private Long id;
  private Long tenantId;
  private String providerCode;
  private String callbackPath;
  private String signingSecretReference;
  private Boolean enabled;
  private Integer version;
  private LocalDateTime updatedAt;

  public WebhookEndpointRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getProviderCode() { return providerCode; }
  public void setProviderCode(String providerCode) { this.providerCode = providerCode; }
  public String getCallbackPath() { return callbackPath; }
  public void setCallbackPath(String callbackPath) { this.callbackPath = callbackPath; }
  public String getSigningSecretReference() { return signingSecretReference; }
  public void setSigningSecretReference(String signingSecretReference) { this.signingSecretReference = signingSecretReference; }
  public Boolean getEnabled() { return enabled; }
  public void setEnabled(Boolean enabled) { this.enabled = enabled; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
