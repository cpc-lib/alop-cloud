package cc.ivera.alop.infra.infrastructure.persistence.entity;

/** MyBatis persistence row entity for {@code secret_ref}. */
public class SecretRefRowEntity {
  private Long id;
  private Long tenantId;
  private String secretKey;
  private String provider;
  private String vaultPath;
  private Integer keyVersion;
  private String maskedPreview;
  private String status;
  private Integer version;

  public SecretRefRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getSecretKey() { return secretKey; }
  public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
  public String getProvider() { return provider; }
  public void setProvider(String provider) { this.provider = provider; }
  public String getVaultPath() { return vaultPath; }
  public void setVaultPath(String vaultPath) { this.vaultPath = vaultPath; }
  public Integer getKeyVersion() { return keyVersion; }
  public void setKeyVersion(Integer keyVersion) { this.keyVersion = keyVersion; }
  public String getMaskedPreview() { return maskedPreview; }
  public void setMaskedPreview(String maskedPreview) { this.maskedPreview = maskedPreview; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
