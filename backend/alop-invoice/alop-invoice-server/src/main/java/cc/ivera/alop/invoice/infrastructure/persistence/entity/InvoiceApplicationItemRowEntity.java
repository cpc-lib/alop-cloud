package cc.ivera.alop.invoice.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code invoice_application_item} rows. */
public class InvoiceApplicationItemRowEntity {
  private Long id;
  private Long applicationId;
  private Long allocationId;
  private BigDecimal requestedAmount;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getApplicationId() { return applicationId; }
  public void setApplicationId(Long applicationId) { this.applicationId = applicationId; }
  public Long getAllocationId() { return allocationId; }
  public void setAllocationId(Long allocationId) { this.allocationId = allocationId; }
  public BigDecimal getRequestedAmount() { return requestedAmount; }
  public void setRequestedAmount(BigDecimal requestedAmount) { this.requestedAmount = requestedAmount; }
}
