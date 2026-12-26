package cc.ivera.alop.file.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code file_object} rows. */
public class FileObjectRowEntity {
  private Long id;
  private Long tenantId;
  private String objectKey;
  private String bucket;
  private String originalName;
  private String contentType;
  private Long sizeBytes;
  private String sha256;
  private String virusScanStatus;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getObjectKey() { return objectKey; }
  public void setObjectKey(String objectKey) { this.objectKey = objectKey; }
  public String getBucket() { return bucket; }
  public void setBucket(String bucket) { this.bucket = bucket; }
  public String getOriginalName() { return originalName; }
  public void setOriginalName(String originalName) { this.originalName = originalName; }
  public String getContentType() { return contentType; }
  public void setContentType(String contentType) { this.contentType = contentType; }
  public Long getSizeBytes() { return sizeBytes; }
  public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
  public String getSha256() { return sha256; }
  public void setSha256(String sha256) { this.sha256 = sha256; }
  public String getVirusScanStatus() { return virusScanStatus; }
  public void setVirusScanStatus(String virusScanStatus) { this.virusScanStatus = virusScanStatus; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
