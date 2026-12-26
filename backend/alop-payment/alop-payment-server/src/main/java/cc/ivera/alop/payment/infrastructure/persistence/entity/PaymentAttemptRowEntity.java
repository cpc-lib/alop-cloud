package cc.ivera.alop.payment.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code payment_attempt}. */
public class PaymentAttemptRowEntity {
  private Long id;
  private String attemptNo;
  private String channel;
  private String paymentMethod;
  private Long merchantConfigId;
  private String status;
  private LocalDateTime expireAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getAttemptNo() { return attemptNo; }
  public void setAttemptNo(String attemptNo) { this.attemptNo = attemptNo; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public String getPaymentMethod() { return paymentMethod; }
  public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }
  public Long getMerchantConfigId() { return merchantConfigId; }
  public void setMerchantConfigId(Long merchantConfigId) { this.merchantConfigId = merchantConfigId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getExpireAt() { return expireAt; }
  public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }
}
