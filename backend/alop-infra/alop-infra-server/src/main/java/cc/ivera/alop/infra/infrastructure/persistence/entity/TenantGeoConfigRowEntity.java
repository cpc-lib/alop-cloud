package cc.ivera.alop.infra.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis row entity for tenant_geo_config. Never stores plaintext API keys. */
public class TenantGeoConfigRowEntity {

  private Long id;
  private Long tenantId;
  private String mode;
  private String provider;
  private String credentialRef;
  private Integer monthlyQuota;
  private String status;
  private Integer version;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }

  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }

  public String getMode() { return mode; }
  public void setMode(String mode) { this.mode = mode; }

  public String getProvider() { return provider; }
  public void setProvider(String provider) { this.provider = provider; }

  public String getCredentialRef() { return credentialRef; }
  public void setCredentialRef(String credentialRef) { this.credentialRef = credentialRef; }

  public Integer getMonthlyQuota() { return monthlyQuota; }
  public void setMonthlyQuota(Integer monthlyQuota) { this.monthlyQuota = monthlyQuota; }

  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }

  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }

  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
