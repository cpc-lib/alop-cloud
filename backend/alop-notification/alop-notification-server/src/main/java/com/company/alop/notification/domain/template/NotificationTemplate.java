package com.company.alop.notification.domain.template;

import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import java.util.Objects;

/**
 * Versioned notification template aggregate (DOMAIN-SPEC section 3).
 */
public final class NotificationTemplate {

  private final long id;
  private final long tenantId;
  private final String templateCode;
  private final NotificationChannel channel;
  private final NotificationCategory category;
  private final int versionNo;
  private final String subjectTemplate;
  private final String bodyTemplate;
  private final String plainTextTemplate;
  private final String providerTemplateRef;
  private final String status;

  public NotificationTemplate(
      long id,
      long tenantId,
      String templateCode,
      NotificationChannel channel,
      NotificationCategory category,
      int versionNo,
      String subjectTemplate,
      String bodyTemplate,
      String plainTextTemplate,
      String providerTemplateRef,
      String status) {
    if (tenantId <= 0 || versionNo <= 0) {
      throw new IllegalArgumentException("tenantId and versionNo must be positive");
    }
    if (templateCode == null || templateCode.isBlank()) {
      throw new IllegalArgumentException("templateCode must not be blank");
    }
    if (bodyTemplate == null || bodyTemplate.isBlank()) {
      throw new IllegalArgumentException("bodyTemplate must not be blank");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.templateCode = templateCode.trim();
    this.channel = Objects.requireNonNull(channel, "channel must not be null");
    this.category = Objects.requireNonNull(category, "category must not be null");
    this.versionNo = versionNo;
    this.subjectTemplate = subjectTemplate;
    this.bodyTemplate = bodyTemplate;
    this.plainTextTemplate = plainTextTemplate;
    this.providerTemplateRef = providerTemplateRef;
    this.status = (status == null || status.isBlank()) ? "ACTIVE" : status.trim().toUpperCase();
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String templateCode() { return templateCode; }
  public NotificationChannel channel() { return channel; }
  public NotificationCategory category() { return category; }
  public int versionNo() { return versionNo; }
  public String subjectTemplate() { return subjectTemplate; }
  public String bodyTemplate() { return bodyTemplate; }
  public String plainTextTemplate() { return plainTextTemplate; }
  public String providerTemplateRef() { return providerTemplateRef; }
  public String status() { return status; }

  public boolean isActive() {
    return "ACTIVE".equals(status);
  }
}
