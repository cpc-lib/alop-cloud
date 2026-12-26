package cc.ivera.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Strongly-typed MyBatis persistence entity for {@code withdraw_order}.
 */
public class WithdrawOrderEntity {

  private Long id;
  private Long tenantId;
  private String withdrawNo;
  private Long applicantUserId;
  private String sourceType;
  private Long sourceId;
  private String channel;
  private String merchantMode;
  private String credentialRef;
  private BigDecimal amount;
  private String currency;
  private String payeeName;
  private String payeeAccountMasked;
  private String payeeBankName;
  private String originalPaymentNo;
  private String status;
  private String providerBillNo;
  private String failReason;
  private Long reviewedBy;
  private LocalDateTime reviewedAt;
  private LocalDateTime finishedAt;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }

  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }

  public String getWithdrawNo() { return withdrawNo; }
  public void setWithdrawNo(String withdrawNo) { this.withdrawNo = withdrawNo; }

  public Long getApplicantUserId() { return applicantUserId; }
  public void setApplicantUserId(Long applicantUserId) { this.applicantUserId = applicantUserId; }

  public String getSourceType() { return sourceType; }
  public void setSourceType(String sourceType) { this.sourceType = sourceType; }

  public Long getSourceId() { return sourceId; }
  public void setSourceId(Long sourceId) { this.sourceId = sourceId; }

  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }

  public String getMerchantMode() { return merchantMode; }
  public void setMerchantMode(String merchantMode) { this.merchantMode = merchantMode; }

  public String getCredentialRef() { return credentialRef; }
  public void setCredentialRef(String credentialRef) { this.credentialRef = credentialRef; }

  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }

  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }

  public String getPayeeName() { return payeeName; }
  public void setPayeeName(String payeeName) { this.payeeName = payeeName; }

  public String getPayeeAccountMasked() { return payeeAccountMasked; }
  public void setPayeeAccountMasked(String payeeAccountMasked) { this.payeeAccountMasked = payeeAccountMasked; }

  public String getPayeeBankName() { return payeeBankName; }
  public void setPayeeBankName(String payeeBankName) { this.payeeBankName = payeeBankName; }

  public String getOriginalPaymentNo() { return originalPaymentNo; }
  public void setOriginalPaymentNo(String originalPaymentNo) { this.originalPaymentNo = originalPaymentNo; }

  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }

  public String getProviderBillNo() { return providerBillNo; }
  public void setProviderBillNo(String providerBillNo) { this.providerBillNo = providerBillNo; }

  public String getFailReason() { return failReason; }
  public void setFailReason(String failReason) { this.failReason = failReason; }

  public Long getReviewedBy() { return reviewedBy; }
  public void setReviewedBy(Long reviewedBy) { this.reviewedBy = reviewedBy; }

  public LocalDateTime getReviewedAt() { return reviewedAt; }
  public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }

  public LocalDateTime getFinishedAt() { return finishedAt; }
  public void setFinishedAt(LocalDateTime finishedAt) { this.finishedAt = finishedAt; }

  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }

  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
