package cc.ivera.alop.file.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code tenant_storage_quota} rows. */
public class FileQuotaRowEntity {
  private Long maxStorageBytes;
  private Long usedStorageBytes;
  private Integer version;

  public Long getMaxStorageBytes() { return maxStorageBytes; }
  public void setMaxStorageBytes(Long maxStorageBytes) { this.maxStorageBytes = maxStorageBytes; }
  public Long getUsedStorageBytes() { return usedStorageBytes; }
  public void setUsedStorageBytes(Long usedStorageBytes) { this.usedStorageBytes = usedStorageBytes; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
