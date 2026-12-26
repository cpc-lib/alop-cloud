package cc.ivera.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Strongly-typed MyBatis persistence entity for {@code asset_certificate}. */
public class AssetCertificateEntity {
  private Long id;
  private Long tenantId;
  private Long assetId;
  private Long resourceUnitId;
  private String certType;
  private String certNo;
  private String ownerUnitName;
  private String issuingAuthority;
  private BigDecimal certArea;
  private String usageType;
  private LocalDate issuedDate;
  private LocalDate expireDate;
  private String encumbranceStatus;
  private String status;
  private Long fileId;
  private String remark;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAssetId() { return assetId; }
  public void setAssetId(Long assetId) { this.assetId = assetId; }
  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public String getCertType() { return certType; }
  public void setCertType(String certType) { this.certType = certType; }
  public String getCertNo() { return certNo; }
  public void setCertNo(String certNo) { this.certNo = certNo; }
  public String getOwnerUnitName() { return ownerUnitName; }
  public void setOwnerUnitName(String ownerUnitName) { this.ownerUnitName = ownerUnitName; }
  public String getIssuingAuthority() { return issuingAuthority; }
  public void setIssuingAuthority(String issuingAuthority) { this.issuingAuthority = issuingAuthority; }
  public BigDecimal getCertArea() { return certArea; }
  public void setCertArea(BigDecimal certArea) { this.certArea = certArea; }
  public String getUsageType() { return usageType; }
  public void setUsageType(String usageType) { this.usageType = usageType; }
  public LocalDate getIssuedDate() { return issuedDate; }
  public void setIssuedDate(LocalDate issuedDate) { this.issuedDate = issuedDate; }
  public LocalDate getExpireDate() { return expireDate; }
  public void setExpireDate(LocalDate expireDate) { this.expireDate = expireDate; }
  public String getEncumbranceStatus() { return encumbranceStatus; }
  public void setEncumbranceStatus(String encumbranceStatus) { this.encumbranceStatus = encumbranceStatus; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getFileId() { return fileId; }
  public void setFileId(Long fileId) { this.fileId = fileId; }
  public String getRemark() { return remark; }
  public void setRemark(String remark) { this.remark = remark; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
