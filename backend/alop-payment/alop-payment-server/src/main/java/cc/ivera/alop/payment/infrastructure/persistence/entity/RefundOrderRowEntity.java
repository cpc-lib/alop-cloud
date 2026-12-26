package cc.ivera.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis persistence projection for {@code refund_order}. */
public class RefundOrderRowEntity {
  private Long id;
  private Long tenantId;
  private String refundNo;
  private Long paymentOrderId;
  private Long originalTransactionId;
  private BigDecimal refundAmount;
  private String reason;
  private String refundReservationId;
  private String status;
  private String providerRefundNo;
  private LocalDateTime unknownSince;
  private LocalDateTime succeededAt;
  private LocalDateTime failedAt;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
  private String currency;
  private String paymentNo;
  private String channel;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getRefundNo() { return refundNo; }
  public void setRefundNo(String refundNo) { this.refundNo = refundNo; }
  public Long getPaymentOrderId() { return paymentOrderId; }
  public void setPaymentOrderId(Long paymentOrderId) { this.paymentOrderId = paymentOrderId; }
  public Long getOriginalTransactionId() { return originalTransactionId; }
  public void setOriginalTransactionId(Long originalTransactionId) { this.originalTransactionId = originalTransactionId; }
  public BigDecimal getRefundAmount() { return refundAmount; }
  public void setRefundAmount(BigDecimal refundAmount) { this.refundAmount = refundAmount; }
  public String getReason() { return reason; }
  public void setReason(String reason) { this.reason = reason; }
  public String getRefundReservationId() { return refundReservationId; }
  public void setRefundReservationId(String refundReservationId) { this.refundReservationId = refundReservationId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getProviderRefundNo() { return providerRefundNo; }
  public void setProviderRefundNo(String providerRefundNo) { this.providerRefundNo = providerRefundNo; }
  public LocalDateTime getUnknownSince() { return unknownSince; }
  public void setUnknownSince(LocalDateTime unknownSince) { this.unknownSince = unknownSince; }
  public LocalDateTime getSucceededAt() { return succeededAt; }
  public void setSucceededAt(LocalDateTime succeededAt) { this.succeededAt = succeededAt; }
  public LocalDateTime getFailedAt() { return failedAt; }
  public void setFailedAt(LocalDateTime failedAt) { this.failedAt = failedAt; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public String getPaymentNo() { return paymentNo; }
  public void setPaymentNo(String paymentNo) { this.paymentNo = paymentNo; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
}
