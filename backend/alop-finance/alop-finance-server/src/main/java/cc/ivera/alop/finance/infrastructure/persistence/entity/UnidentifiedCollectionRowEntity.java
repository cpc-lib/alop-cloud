package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code unidentified_collection} rows. */
public class UnidentifiedCollectionRowEntity {
  private Long id;
  private Long tenantId;
  private String sourceType;
  private Long sourceId;
  private String payerNameRaw;
  private String currency;
  private BigDecimal amount;
  private LocalDateTime receivedAt;
  private String status;
  private Long claimedCustomerId;
  private Long claimedAgreementId;
  private Long resultingCollectionId;
  private Long claimedBy;
  private LocalDateTime claimedAt;
  private String claimReason;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getSourceType() { return sourceType; }
  public void setSourceType(String sourceType) { this.sourceType = sourceType; }
  public Long getSourceId() { return sourceId; }
  public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
  public String getPayerNameRaw() { return payerNameRaw; }
  public void setPayerNameRaw(String payerNameRaw) { this.payerNameRaw = payerNameRaw; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public LocalDateTime getReceivedAt() { return receivedAt; }
  public void setReceivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getClaimedCustomerId() { return claimedCustomerId; }
  public void setClaimedCustomerId(Long claimedCustomerId) { this.claimedCustomerId = claimedCustomerId; }
  public Long getClaimedAgreementId() { return claimedAgreementId; }
  public void setClaimedAgreementId(Long claimedAgreementId) { this.claimedAgreementId = claimedAgreementId; }
  public Long getResultingCollectionId() { return resultingCollectionId; }
  public void setResultingCollectionId(Long resultingCollectionId) { this.resultingCollectionId = resultingCollectionId; }
  public Long getClaimedBy() { return claimedBy; }
  public void setClaimedBy(Long claimedBy) { this.claimedBy = claimedBy; }
  public LocalDateTime getClaimedAt() { return claimedAt; }
  public void setClaimedAt(LocalDateTime claimedAt) { this.claimedAt = claimedAt; }
  public String getClaimReason() { return claimReason; }
  public void setClaimReason(String claimReason) { this.claimReason = claimReason; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
