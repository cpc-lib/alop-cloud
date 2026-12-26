package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code handover_order}. */
public class HandoverOrderRowEntity {
  private Long id;
  private String handoverNo;
  private Long agreementId;
  private String handoverType;
  private LocalDateTime plannedAt;
  private LocalDateTime completedAt;
  private String status;
  private Long signedFileId;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getHandoverNo() { return handoverNo; }
  public void setHandoverNo(String handoverNo) { this.handoverNo = handoverNo; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public String getHandoverType() { return handoverType; }
  public void setHandoverType(String handoverType) { this.handoverType = handoverType; }
  public LocalDateTime getPlannedAt() { return plannedAt; }
  public void setPlannedAt(LocalDateTime plannedAt) { this.plannedAt = plannedAt; }
  public LocalDateTime getCompletedAt() { return completedAt; }
  public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getSignedFileId() { return signedFileId; }
  public void setSignedFileId(Long signedFileId) { this.signedFileId = signedFileId; }
}
