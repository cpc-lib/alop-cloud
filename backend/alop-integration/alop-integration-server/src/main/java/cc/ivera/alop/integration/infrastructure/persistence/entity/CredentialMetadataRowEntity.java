package cc.ivera.alop.integration.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** MyBatis persistence row entity for {@code integration_credential_metadata}. */
public class CredentialMetadataRowEntity {
  private Long id;
  private Long tenantId;
  private String providerCode;
  private String keyAlias;
  private String secretReference;
  private Integer keyVersion;
  private String status;
  private LocalDateTime expiresAt;
  private LocalDateTime rotatedAt;
  private String revokeReason;
  private Integer version;

  public CredentialMetadataRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getProviderCode() { return providerCode; }
  public void setProviderCode(String providerCode) { this.providerCode = providerCode; }
  public String getKeyAlias() { return keyAlias; }
  public void setKeyAlias(String keyAlias) { this.keyAlias = keyAlias; }
  public String getSecretReference() { return secretReference; }
  public void setSecretReference(String secretReference) { this.secretReference = secretReference; }
  public Integer getKeyVersion() { return keyVersion; }
  public void setKeyVersion(Integer keyVersion) { this.keyVersion = keyVersion; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getExpiresAt() { return expiresAt; }
  public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
  public LocalDateTime getRotatedAt() { return rotatedAt; }
  public void setRotatedAt(LocalDateTime rotatedAt) { this.rotatedAt = rotatedAt; }
  public String getRevokeReason() { return revokeReason; }
  public void setRevokeReason(String revokeReason) { this.revokeReason = revokeReason; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
