package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code refund_amount_reservation} rows. */
public class RefundReservationRowEntity {
  private Long id;
  private Long tenantId;
  private String reservationNo;
  private String refundRequestId;
  private Long paymentOrderId;
  private Long originalPaymentTransactionId;
  private Long customerId;
  private String currency;
  private BigDecimal requestedAmount;
  private BigDecimal reservedAmount;
  private BigDecimal confirmedAmount;
  private String status;
  private LocalDateTime expireAt;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getReservationNo() { return reservationNo; }
  public void setReservationNo(String reservationNo) { this.reservationNo = reservationNo; }
  public String getRefundRequestId() { return refundRequestId; }
  public void setRefundRequestId(String refundRequestId) { this.refundRequestId = refundRequestId; }
  public Long getPaymentOrderId() { return paymentOrderId; }
  public void setPaymentOrderId(Long paymentOrderId) { this.paymentOrderId = paymentOrderId; }
  public Long getOriginalPaymentTransactionId() { return originalPaymentTransactionId; }
  public void setOriginalPaymentTransactionId(Long originalPaymentTransactionId) { this.originalPaymentTransactionId = originalPaymentTransactionId; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public BigDecimal getRequestedAmount() { return requestedAmount; }
  public void setRequestedAmount(BigDecimal requestedAmount) { this.requestedAmount = requestedAmount; }
  public BigDecimal getReservedAmount() { return reservedAmount; }
  public void setReservedAmount(BigDecimal reservedAmount) { this.reservedAmount = reservedAmount; }
  public BigDecimal getConfirmedAmount() { return confirmedAmount; }
  public void setConfirmedAmount(BigDecimal confirmedAmount) { this.confirmedAmount = confirmedAmount; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getExpireAt() { return expireAt; }
  public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
