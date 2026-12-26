package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis persistence entity for {@code channel_statement_item}. */
public class ChannelStatementItemEntity {
  private Long id;
  private Long tenantId;
  private Long statementId;
  private String channelTradeNo;
  private String merchantOrderNo;
  private String tradeType;
  private BigDecimal amount;
  private String currency;
  private String status;
  private LocalDateTime occurredAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getStatementId() { return statementId; }
  public void setStatementId(Long statementId) { this.statementId = statementId; }
  public String getChannelTradeNo() { return channelTradeNo; }
  public void setChannelTradeNo(String channelTradeNo) { this.channelTradeNo = channelTradeNo; }
  public String getMerchantOrderNo() { return merchantOrderNo; }
  public void setMerchantOrderNo(String merchantOrderNo) { this.merchantOrderNo = merchantOrderNo; }
  public String getTradeType() { return tradeType; }
  public void setTradeType(String tradeType) { this.tradeType = tradeType; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getOccurredAt() { return occurredAt; }
  public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
}
