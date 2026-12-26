package cc.ivera.alop.ap.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code supplier} rows. */
public class SupplierRowEntity {
  private Long id;
  private Long tenantId;
  private String supplierNo;
  private String supplierName;
  private String supplierType;
  private String taxNo;
  private String bankName;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getSupplierNo() { return supplierNo; }
  public void setSupplierNo(String supplierNo) { this.supplierNo = supplierNo; }
  public String getSupplierName() { return supplierName; }
  public void setSupplierName(String supplierName) { this.supplierName = supplierName; }
  public String getSupplierType() { return supplierType; }
  public void setSupplierType(String supplierType) { this.supplierType = supplierType; }
  public String getTaxNo() { return taxNo; }
  public void setTaxNo(String taxNo) { this.taxNo = taxNo; }
  public String getBankName() { return bankName; }
  public void setBankName(String bankName) { this.bankName = bankName; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
