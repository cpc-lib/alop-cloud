package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code prelisting_record}. */
public class PrelistingRecordRowEntity {
  private Long id;
  private Long tenantId;
  private Long agreementId;
  private Long renewalPriorityId;
  private Long resourceUnitId;
  private String listingNo;
  private BigDecimal askingMonthlyRent;
  private String currency;
  private LocalDate availableFromDate;
  private LocalDate earliestPrelistDate;
  private Boolean incumbentCanBid;
  private String status;
  private Long winningBidId;
  private Long publishedBy;
  private LocalDateTime publishedAt;
  private String remark;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public Long getRenewalPriorityId() { return renewalPriorityId; }
  public void setRenewalPriorityId(Long renewalPriorityId) { this.renewalPriorityId = renewalPriorityId; }
  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public String getListingNo() { return listingNo; }
  public void setListingNo(String listingNo) { this.listingNo = listingNo; }
  public BigDecimal getAskingMonthlyRent() { return askingMonthlyRent; }
  public void setAskingMonthlyRent(BigDecimal askingMonthlyRent) { this.askingMonthlyRent = askingMonthlyRent; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public LocalDate getAvailableFromDate() { return availableFromDate; }
  public void setAvailableFromDate(LocalDate availableFromDate) { this.availableFromDate = availableFromDate; }
  public LocalDate getEarliestPrelistDate() { return earliestPrelistDate; }
  public void setEarliestPrelistDate(LocalDate earliestPrelistDate) { this.earliestPrelistDate = earliestPrelistDate; }
  public Boolean getIncumbentCanBid() { return incumbentCanBid; }
  public void setIncumbentCanBid(Boolean incumbentCanBid) { this.incumbentCanBid = incumbentCanBid; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getWinningBidId() { return winningBidId; }
  public void setWinningBidId(Long winningBidId) { this.winningBidId = winningBidId; }
  public Long getPublishedBy() { return publishedBy; }
  public void setPublishedBy(Long publishedBy) { this.publishedBy = publishedBy; }
  public LocalDateTime getPublishedAt() { return publishedAt; }
  public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }
  public String getRemark() { return remark; }
  public void setRemark(String remark) { this.remark = remark; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
