package cc.ivera.alop.file.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code file_binding} rows. */
public class FileBindingRowEntity {
  private Long id;
  private Long tenantId;
  private Long fileId;
  private String businessType;
  private Long businessId;
  private String tag;
  private Long boundBy;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getFileId() { return fileId; }
  public void setFileId(Long fileId) { this.fileId = fileId; }
  public String getBusinessType() { return businessType; }
  public void setBusinessType(String businessType) { this.businessType = businessType; }
  public Long getBusinessId() { return businessId; }
  public void setBusinessId(Long businessId) { this.businessId = businessId; }
  public String getTag() { return tag; }
  public void setTag(String tag) { this.tag = tag; }
  public Long getBoundBy() { return boundBy; }
  public void setBoundBy(Long boundBy) { this.boundBy = boundBy; }
}
