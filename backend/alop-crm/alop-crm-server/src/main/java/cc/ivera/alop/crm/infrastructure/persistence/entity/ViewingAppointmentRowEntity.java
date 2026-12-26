package cc.ivera.alop.crm.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code viewing_appointment} rows. */
public class ViewingAppointmentRowEntity {
  private Long id;
  private String viewingNo;
  private Long customerId;
  private LocalDateTime appointmentTime;
  private Long advisorId;
  private String status;
  private String intentionLevel;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getViewingNo() { return viewingNo; }
  public void setViewingNo(String viewingNo) { this.viewingNo = viewingNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public LocalDateTime getAppointmentTime() { return appointmentTime; }
  public void setAppointmentTime(LocalDateTime appointmentTime) { this.appointmentTime = appointmentTime; }
  public Long getAdvisorId() { return advisorId; }
  public void setAdvisorId(Long advisorId) { this.advisorId = advisorId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getIntentionLevel() { return intentionLevel; }
  public void setIntentionLevel(String intentionLevel) { this.intentionLevel = intentionLevel; }
}
