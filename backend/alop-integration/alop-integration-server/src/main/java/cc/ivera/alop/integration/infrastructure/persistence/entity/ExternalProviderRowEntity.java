package cc.ivera.alop.integration.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** MyBatis persistence row entity for {@code integration_provider}. */
public class ExternalProviderRowEntity {
  private Long id;
  private Long tenantId;
  private String providerCode;
  private String displayName;
  private String providerType;
  private String endpointUrl;
  private Long credentialMetadataId;
  private String status;
  private Integer version;
  private LocalDateTime updatedAt;

  public ExternalProviderRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getProviderCode() { return providerCode; }
  public void setProviderCode(String providerCode) { this.providerCode = providerCode; }
  public String getDisplayName() { return displayName; }
  public void setDisplayName(String displayName) { this.displayName = displayName; }
  public String getProviderType() { return providerType; }
  public void setProviderType(String providerType) { this.providerType = providerType; }
  public String getEndpointUrl() { return endpointUrl; }
  public void setEndpointUrl(String endpointUrl) { this.endpointUrl = endpointUrl; }
  public Long getCredentialMetadataId() { return credentialMetadataId; }
  public void setCredentialMetadataId(Long credentialMetadataId) { this.credentialMetadataId = credentialMetadataId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
