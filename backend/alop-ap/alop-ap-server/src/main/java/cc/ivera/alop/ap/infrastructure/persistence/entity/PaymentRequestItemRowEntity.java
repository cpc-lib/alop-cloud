package cc.ivera.alop.ap.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code payment_request_item} rows. */
public class PaymentRequestItemRowEntity {
  private Long id;
  private Long tenantId;
  private Long paymentRequestId;
  private Long payableId;
  private BigDecimal amount;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getPaymentRequestId() { return paymentRequestId; }
  public void setPaymentRequestId(Long paymentRequestId) { this.paymentRequestId = paymentRequestId; }
  public Long getPayableId() { return payableId; }
  public void setPayableId(Long payableId) { this.payableId = payableId; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
}
