package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code invoice_quota_reservation} rows. */
public class InvoiceQuotaReservationRowEntity {
  private Long id;
  private Long allocationId;
  private Long invoiceApplicationId;
  private BigDecimal reservedAmount;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getAllocationId() { return allocationId; }
  public void setAllocationId(Long allocationId) { this.allocationId = allocationId; }
  public Long getInvoiceApplicationId() { return invoiceApplicationId; }
  public void setInvoiceApplicationId(Long invoiceApplicationId) { this.invoiceApplicationId = invoiceApplicationId; }
  public BigDecimal getReservedAmount() { return reservedAmount; }
  public void setReservedAmount(BigDecimal reservedAmount) { this.reservedAmount = reservedAmount; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
