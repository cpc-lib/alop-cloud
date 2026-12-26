package cc.ivera.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis persistence projection for {@code payment_order}. */
public class PaymentOrderRowEntity {
  private Long id;
  private Long tenantId;
  private String paymentNo;
  private Long customerId;
  private String paymentScene;
  private String channel;
  private String currency;
  private BigDecimal amount;
  private String status;
  private LocalDateTime expireAt;
  private LocalDateTime paidAt;
  private LocalDateTime closedAt;
  private Long activeAttemptId;
  private Long paidTransactionId;
  private String idempotencyKey;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getPaymentNo() { return paymentNo; }
  public void setPaymentNo(String paymentNo) { this.paymentNo = paymentNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public String getPaymentScene() { return paymentScene; }
  public void setPaymentScene(String paymentScene) { this.paymentScene = paymentScene; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getExpireAt() { return expireAt; }
  public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }
  public LocalDateTime getPaidAt() { return paidAt; }
  public void setPaidAt(LocalDateTime paidAt) { this.paidAt = paidAt; }
  public LocalDateTime getClosedAt() { return closedAt; }
  public void setClosedAt(LocalDateTime closedAt) { this.closedAt = closedAt; }
  public Long getActiveAttemptId() { return activeAttemptId; }
  public void setActiveAttemptId(Long activeAttemptId) { this.activeAttemptId = activeAttemptId; }
  public Long getPaidTransactionId() { return paidTransactionId; }
  public void setPaidTransactionId(Long paidTransactionId) { this.paidTransactionId = paidTransactionId; }
  public String getIdempotencyKey() { return idempotencyKey; }
  public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
