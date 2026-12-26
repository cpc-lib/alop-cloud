package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** L3 reconciliation mismatch projection (collection vs posted allocations). */
public class CollectionAllocationMismatchEntity {
  private Long collectionId;
  private String collectionNo;
  private BigDecimal collectionAmount;
  private BigDecimal recordedAllocatedAmount;
  private BigDecimal recordedUnallocatedAmount;
  private BigDecimal actualAllocatedAmount;

  public Long getCollectionId() { return collectionId; }
  public void setCollectionId(Long collectionId) { this.collectionId = collectionId; }
  public String getCollectionNo() { return collectionNo; }
  public void setCollectionNo(String collectionNo) { this.collectionNo = collectionNo; }
  public BigDecimal getCollectionAmount() { return collectionAmount; }
  public void setCollectionAmount(BigDecimal collectionAmount) { this.collectionAmount = collectionAmount; }
  public BigDecimal getRecordedAllocatedAmount() { return recordedAllocatedAmount; }
  public void setRecordedAllocatedAmount(BigDecimal recordedAllocatedAmount) { this.recordedAllocatedAmount = recordedAllocatedAmount; }
  public BigDecimal getRecordedUnallocatedAmount() { return recordedUnallocatedAmount; }
  public void setRecordedUnallocatedAmount(BigDecimal recordedUnallocatedAmount) { this.recordedUnallocatedAmount = recordedUnallocatedAmount; }
  public BigDecimal getActualAllocatedAmount() { return actualAllocatedAmount; }
  public void setActualAllocatedAmount(BigDecimal actualAllocatedAmount) { this.actualAllocatedAmount = actualAllocatedAmount; }
}
