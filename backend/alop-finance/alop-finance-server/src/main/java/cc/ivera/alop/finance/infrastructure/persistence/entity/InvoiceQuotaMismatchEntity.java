package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** L4 reconciliation mismatch projection (allocation vs Nuonuo invoice quota reservation). */
public class InvoiceQuotaMismatchEntity {
  private Long allocationId;
  private String allocationStatus;
  private BigDecimal allocationAmount;
  private BigDecimal activeReservedAmount;

  public Long getAllocationId() { return allocationId; }
  public void setAllocationId(Long allocationId) { this.allocationId = allocationId; }
  public String getAllocationStatus() { return allocationStatus; }
  public void setAllocationStatus(String allocationStatus) { this.allocationStatus = allocationStatus; }
  public BigDecimal getAllocationAmount() { return allocationAmount; }
  public void setAllocationAmount(BigDecimal allocationAmount) { this.allocationAmount = allocationAmount; }
  public BigDecimal getActiveReservedAmount() { return activeReservedAmount; }
  public void setActiveReservedAmount(BigDecimal activeReservedAmount) { this.activeReservedAmount = activeReservedAmount; }
}
