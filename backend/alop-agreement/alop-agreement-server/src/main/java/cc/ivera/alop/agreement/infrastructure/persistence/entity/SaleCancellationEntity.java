package cc.ivera.alop.agreement.infrastructure.persistence.entity;

/** Strongly-typed MyBatis persistence projection for {@code sale_cancellation}. */
public class SaleCancellationEntity {
  private Long applicantId;
  private String sourceType;
  private Long sourceId;

  public Long getApplicantId() { return applicantId; }
  public void setApplicantId(Long applicantId) { this.applicantId = applicantId; }
  public String getSourceType() { return sourceType; }
  public void setSourceType(String sourceType) { this.sourceType = sourceType; }
  public Long getSourceId() { return sourceId; }
  public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
}
