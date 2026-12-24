package com.company.alop.notification.application.assembler;

import com.company.alop.notification.api.dto.NotificationDeliveryDto;
import com.company.alop.notification.api.dto.TemplatePreviewResponseDto;
import com.company.alop.notification.application.service.NotificationManagementService;
import com.company.alop.notification.domain.dedup.NotificationDedupKey;
import com.company.alop.notification.domain.delivery.NotificationDelivery;
import java.util.Map;

/**
 * Assembler mapping domain models and service views into {@code alop-notification-api} DTOs.
 */
public final class NotificationDtoAssembler {

  private NotificationDtoAssembler() {}

  public static NotificationDeliveryDto toDeliveryDto(NotificationManagementService.DeliveryView view) {
    return new NotificationDeliveryDto(
        view.id(),
        view.tenantId(),
        view.notificationMessageId(),
        view.channel(),
        view.templateCode(),
        view.templateVersion(),
        view.providerCode(),
        view.providerMessageId(),
        view.status(),
        view.retryCount(),
        view.version());
  }

  public static NotificationDeliveryDto toDeliveryDto(NotificationDelivery delivery, long messageId) {
    return new NotificationDeliveryDto(
        delivery.id(),
        delivery.tenantId(),
        messageId,
        delivery.channel(),
        null,
        0,
        null,
        delivery.providerMessageId(),
        delivery.status().name(),
        0,
        0);
  }

  public static TemplatePreviewResponseDto toPreviewResponse(Map<String, Object> rawPreview) {
    String subject = String.valueOf(rawPreview.getOrDefault("renderedSubject", ""));
    String body = String.valueOf(rawPreview.getOrDefault("renderedBody", ""));
    String hash = NotificationDedupKey.sha256Hex(subject + "\n" + body);
    Object versionObj = rawPreview.get("versionNo");
    int version = versionObj instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(versionObj));
    return new TemplatePreviewResponseDto(
        String.valueOf(rawPreview.getOrDefault("templateCode", "")),
        String.valueOf(rawPreview.getOrDefault("channel", "")),
        version,
        subject,
        body,
        hash);
  }
}
