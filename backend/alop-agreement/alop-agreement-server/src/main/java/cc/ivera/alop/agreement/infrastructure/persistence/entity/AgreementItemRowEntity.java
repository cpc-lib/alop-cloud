package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code agreement_item}. */
public class AgreementItemRowEntity {
  private Long resourceUnitId;
  private Long offeringId;
  private LocalDateTime startTime;
  private LocalDateTime endTime;

  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public Long getOfferingId() { return offeringId; }
  public void setOfferingId(Long offeringId) { this.offeringId = offeringId; }
  public LocalDateTime getStartTime() { return startTime; }
  public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
  public LocalDateTime getEndTime() { return endTime; }
  public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
}
