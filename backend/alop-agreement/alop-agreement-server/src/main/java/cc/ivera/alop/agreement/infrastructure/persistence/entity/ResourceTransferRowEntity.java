package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code resource_transfer}. */
public class ResourceTransferRowEntity {
  private Long id;
  private Long tenantId;
  private String transferNo;
  private Long agreementId;
  private Long customerId;
  private Long fromResourceUnitId;
  private Long toResourceUnitId;
  private LocalDateTime requestedEffectiveAt;
  private String reasonType;
  private String reason;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getTransferNo() { return transferNo; }
  public void setTransferNo(String transferNo) { this.transferNo = transferNo; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public Long getFromResourceUnitId() { return fromResourceUnitId; }
  public void setFromResourceUnitId(Long fromResourceUnitId) { this.fromResourceUnitId = fromResourceUnitId; }
  public Long getToResourceUnitId() { return toResourceUnitId; }
  public void setToResourceUnitId(Long toResourceUnitId) { this.toResourceUnitId = toResourceUnitId; }
  public LocalDateTime getRequestedEffectiveAt() { return requestedEffectiveAt; }
  public void setRequestedEffectiveAt(LocalDateTime requestedEffectiveAt) { this.requestedEffectiveAt = requestedEffectiveAt; }
  public String getReasonType() { return reasonType; }
  public void setReasonType(String reasonType) { this.reasonType = reasonType; }
  public String getReason() { return reason; }
  public void setReason(String reason) { this.reason = reason; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
