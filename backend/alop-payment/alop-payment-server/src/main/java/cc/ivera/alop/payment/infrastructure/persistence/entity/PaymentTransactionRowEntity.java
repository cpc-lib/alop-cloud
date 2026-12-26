package cc.ivera.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis persistence projection for {@code payment_transaction}. */
public class PaymentTransactionRowEntity {
  private Long id;
  private Long tenantId;
  private Long paymentOrderId;
  private Long attemptId;
  private String channel;
  private String providerMerchantId;
  private String providerAppId;
  private String channelTradeNo;
  private String transactionType;
  private BigDecimal amount;
  private String currency;
  private String status;
  private LocalDateTime occurredAt;
  private String rawPayloadHash;
  private String lastStatusSource;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getPaymentOrderId() { return paymentOrderId; }
  public void setPaymentOrderId(Long paymentOrderId) { this.paymentOrderId = paymentOrderId; }
  public Long getAttemptId() { return attemptId; }
  public void setAttemptId(Long attemptId) { this.attemptId = attemptId; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public String getProviderMerchantId() { return providerMerchantId; }
  public void setProviderMerchantId(String providerMerchantId) { this.providerMerchantId = providerMerchantId; }
  public String getProviderAppId() { return providerAppId; }
  public void setProviderAppId(String providerAppId) { this.providerAppId = providerAppId; }
  public String getChannelTradeNo() { return channelTradeNo; }
  public void setChannelTradeNo(String channelTradeNo) { this.channelTradeNo = channelTradeNo; }
  public String getTransactionType() { return transactionType; }
  public void setTransactionType(String transactionType) { this.transactionType = transactionType; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getOccurredAt() { return occurredAt; }
  public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
  public String getRawPayloadHash() { return rawPayloadHash; }
  public void setRawPayloadHash(String rawPayloadHash) { this.rawPayloadHash = rawPayloadHash; }
  public String getLastStatusSource() { return lastStatusSource; }
  public void setLastStatusSource(String lastStatusSource) { this.lastStatusSource = lastStatusSource; }
}
