package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code renewal_bidding_entry}. */
public class RenewalBiddingEntryRowEntity {
  private Long id;
  private Long tenantId;
  private Long prelistingId;
  private Long agreementId;
  private String bidderType;
  private Long bidderCustomerId;
  private String bidderName;
  private BigDecimal bidMonthlyRent;
  private Integer proposedTermMonths;
  private String currency;
  private String remark;
  private String status;
  private Integer version;
  private LocalDateTime createdAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getPrelistingId() { return prelistingId; }
  public void setPrelistingId(Long prelistingId) { this.prelistingId = prelistingId; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public String getBidderType() { return bidderType; }
  public void setBidderType(String bidderType) { this.bidderType = bidderType; }
  public Long getBidderCustomerId() { return bidderCustomerId; }
  public void setBidderCustomerId(Long bidderCustomerId) { this.bidderCustomerId = bidderCustomerId; }
  public String getBidderName() { return bidderName; }
  public void setBidderName(String bidderName) { this.bidderName = bidderName; }
  public BigDecimal getBidMonthlyRent() { return bidMonthlyRent; }
  public void setBidMonthlyRent(BigDecimal bidMonthlyRent) { this.bidMonthlyRent = bidMonthlyRent; }
  public Integer getProposedTermMonths() { return proposedTermMonths; }
  public void setProposedTermMonths(Integer proposedTermMonths) { this.proposedTermMonths = proposedTermMonths; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public String getRemark() { return remark; }
  public void setRemark(String remark) { this.remark = remark; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
