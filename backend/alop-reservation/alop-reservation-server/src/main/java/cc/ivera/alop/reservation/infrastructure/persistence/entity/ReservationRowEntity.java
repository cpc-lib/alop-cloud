package cc.ivera.alop.reservation.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code reservation} rows. */
public class ReservationRowEntity {
  private Long id;
  private Long tenantId;
  private String reservationNo;
  private Long customerId;
  private Long quotationVersionId;
  private LocalDateTime holdExpireAt;
  private String status;
  private Long convertedAgreementId;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getReservationNo() { return reservationNo; }
  public void setReservationNo(String reservationNo) { this.reservationNo = reservationNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public Long getQuotationVersionId() { return quotationVersionId; }
  public void setQuotationVersionId(Long quotationVersionId) { this.quotationVersionId = quotationVersionId; }
  public LocalDateTime getHoldExpireAt() { return holdExpireAt; }
  public void setHoldExpireAt(LocalDateTime holdExpireAt) { this.holdExpireAt = holdExpireAt; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getConvertedAgreementId() { return convertedAgreementId; }
  public void setConvertedAgreementId(Long convertedAgreementId) { this.convertedAgreementId = convertedAgreementId; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
