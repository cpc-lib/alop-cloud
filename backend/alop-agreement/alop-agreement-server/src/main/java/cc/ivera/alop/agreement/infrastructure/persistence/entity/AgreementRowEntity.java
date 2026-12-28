package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code agreement}. */
public class AgreementRowEntity {
  private Long id;
  private Long tenantId;
  private String agreementNo;
  private String agreementType;
  private Long customerId;
  private Long sourceReservationId;
  private Long previousAgreementId;
  private LocalDateTime startTime;
  private LocalDateTime endTime;
  private String currency;
  private BigDecimal totalAmount;
  private BigDecimal depositAmount;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getAgreementNo() { return agreementNo; }
  public void setAgreementNo(String agreementNo) { this.agreementNo = agreementNo; }
  public String getAgreementType() { return agreementType; }
  public void setAgreementType(String agreementType) { this.agreementType = agreementType; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public Long getSourceReservationId() { return sourceReservationId; }
  public void setSourceReservationId(Long sourceReservationId) { this.sourceReservationId = sourceReservationId; }
  public Long getPreviousAgreementId() { return previousAgreementId; }
  public void setPreviousAgreementId(Long previousAgreementId) { this.previousAgreementId = previousAgreementId; }
  public LocalDateTime getStartTime() { return startTime; }
  public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
  public LocalDateTime getEndTime() { return endTime; }
  public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public BigDecimal getTotalAmount() { return totalAmount; }
  public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
  public BigDecimal getDepositAmount() { return depositAmount; }
  public void setDepositAmount(BigDecimal depositAmount) { this.depositAmount = depositAmount; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
