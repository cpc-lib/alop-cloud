package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code collection_record} in reconciliation center. */
public class CollectionRecordRowEntity {
  private Long id;
  private Long tenantId;
  private String collectionNo;
  private Long customerId;
  private String collectionType;
  private String sourceType;
  private Long sourceId;
  private String currency;
  private BigDecimal amount;
  private LocalDateTime collectionDate;
  private String status;
  private BigDecimal allocatedAmount;
  private BigDecimal unallocatedAmount;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getCollectionNo() { return collectionNo; }
  public void setCollectionNo(String collectionNo) { this.collectionNo = collectionNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public String getCollectionType() { return collectionType; }
  public void setCollectionType(String collectionType) { this.collectionType = collectionType; }
  public String getSourceType() { return sourceType; }
  public void setSourceType(String sourceType) { this.sourceType = sourceType; }
  public Long getSourceId() { return sourceId; }
  public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public LocalDateTime getCollectionDate() { return collectionDate; }
  public void setCollectionDate(LocalDateTime collectionDate) { this.collectionDate = collectionDate; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public BigDecimal getAllocatedAmount() { return allocatedAmount; }
  public void setAllocatedAmount(BigDecimal allocatedAmount) { this.allocatedAmount = allocatedAmount; }
  public BigDecimal getUnallocatedAmount() { return unallocatedAmount; }
  public void setUnallocatedAmount(BigDecimal unallocatedAmount) { this.unallocatedAmount = unallocatedAmount; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
