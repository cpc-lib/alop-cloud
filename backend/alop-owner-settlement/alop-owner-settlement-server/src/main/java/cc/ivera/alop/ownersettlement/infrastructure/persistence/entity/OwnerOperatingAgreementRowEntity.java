package cc.ivera.alop.ownersettlement.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code owner_operating_agreement} rows. */
public class OwnerOperatingAgreementRowEntity {
  private Long id;
  private Long tenantId;
  private Long ownerId;
  private Long assetId;
  private String agreementNo;
  private LocalDateTime effectiveFrom;
  private LocalDateTime effectiveTo;
  private String status;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getOwnerId() { return ownerId; }
  public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
  public Long getAssetId() { return assetId; }
  public void setAssetId(Long assetId) { this.assetId = assetId; }
  public String getAgreementNo() { return agreementNo; }
  public void setAgreementNo(String agreementNo) { this.agreementNo = agreementNo; }
  public LocalDateTime getEffectiveFrom() { return effectiveFrom; }
  public void setEffectiveFrom(LocalDateTime effectiveFrom) { this.effectiveFrom = effectiveFrom; }
  public LocalDateTime getEffectiveTo() { return effectiveTo; }
  public void setEffectiveTo(LocalDateTime effectiveTo) { this.effectiveTo = effectiveTo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
