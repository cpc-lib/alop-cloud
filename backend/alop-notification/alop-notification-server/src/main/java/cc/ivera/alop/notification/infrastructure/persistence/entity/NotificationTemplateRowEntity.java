package cc.ivera.alop.notification.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code notification_template} rows. */
public class NotificationTemplateRowEntity {
  private String subjectTemplate;
  private String bodyTemplate;
  private Integer versionNo;

  public String getSubjectTemplate() { return subjectTemplate; }
  public void setSubjectTemplate(String subjectTemplate) { this.subjectTemplate = subjectTemplate; }
  public String getBodyTemplate() { return bodyTemplate; }
  public void setBodyTemplate(String bodyTemplate) { this.bodyTemplate = bodyTemplate; }
  public Integer getVersionNo() { return versionNo; }
  public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
}
