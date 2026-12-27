package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code security_deposit_transaction} ledger queries. */
public class SecurityDepositTransactionRowEntity {
  private Long id;
  private Long depositAccountId;
  private String transactionType;
  private String sourceType;
  private Long sourceId;
  private BigDecimal amount;
  private String currency;
  private LocalDateTime occurredAt;
  private String reason;
  private Long createdBy;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getDepositAccountId() { return depositAccountId; }
  public void setDepositAccountId(Long depositAccountId) { this.depositAccountId = depositAccountId; }
  public String getTransactionType() { return transactionType; }
  public void setTransactionType(String transactionType) { this.transactionType = transactionType; }
  public String getSourceType() { return sourceType; }
  public void setSourceType(String sourceType) { this.sourceType = sourceType; }
  public Long getSourceId() { return sourceId; }
  public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public LocalDateTime getOccurredAt() { return occurredAt; }
  public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
  public String getReason() { return reason; }
  public void setReason(String reason) { this.reason = reason; }
  public Long getCreatedBy() { return createdBy; }
  public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
}
