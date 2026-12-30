package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code payment_allocation} rows. */
public class PaymentAllocationRowEntity {
  private Long id;
  private Long tenantId;
  private Long collectionId;
  private Long receivableId;
  private BigDecimal allocationAmount;
  private BigDecimal reservedInvoiceAmount;
  private BigDecimal reservedRefundAmount;
  private String allocationType;
  private Long operatorId;
  private LocalDateTime allocatedAt;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getCollectionId() { return collectionId; }
  public void setCollectionId(Long collectionId) { this.collectionId = collectionId; }
  public Long getReceivableId() { return receivableId; }
  public void setReceivableId(Long receivableId) { this.receivableId = receivableId; }
  public BigDecimal getAllocationAmount() { return allocationAmount; }
  public void setAllocationAmount(BigDecimal allocationAmount) { this.allocationAmount = allocationAmount; }
  public BigDecimal getReservedInvoiceAmount() { return reservedInvoiceAmount; }
  public void setReservedInvoiceAmount(BigDecimal reservedInvoiceAmount) { this.reservedInvoiceAmount = reservedInvoiceAmount; }
  public BigDecimal getReservedRefundAmount() { return reservedRefundAmount; }
  public void setReservedRefundAmount(BigDecimal reservedRefundAmount) { this.reservedRefundAmount = reservedRefundAmount; }
  public String getAllocationType() { return allocationType; }
  public void setAllocationType(String allocationType) { this.allocationType = allocationType; }
  public Long getOperatorId() { return operatorId; }
  public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }
  public LocalDateTime getAllocatedAt() { return allocatedAt; }
  public void setAllocatedAt(LocalDateTime allocatedAt) { this.allocatedAt = allocatedAt; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
