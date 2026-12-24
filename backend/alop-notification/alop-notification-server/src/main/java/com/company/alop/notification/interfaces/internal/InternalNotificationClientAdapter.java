package com.company.alop.notification.interfaces.internal;

import com.company.alop.notification.api.client.NotificationInternalClient;
import com.company.alop.notification.api.dto.NotificationDeliveryDto;
import com.company.alop.notification.api.dto.NotificationRequestDto;
import com.company.alop.notification.application.assembler.NotificationDtoAssembler;
import com.company.alop.notification.application.service.NotificationDispatchService;
import com.company.alop.notification.application.service.NotificationManagementService;
import com.company.alop.notification.domain.dedup.NotificationDedupKey;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * In-process internal adapter implementing {@link NotificationInternalClient}.
 */
public final class InternalNotificationClientAdapter implements NotificationInternalClient {

  private final NotificationDispatchService dispatchService;
  private final NotificationManagementService managementService;

  public InternalNotificationClientAdapter(
      NotificationDispatchService dispatchService,
      NotificationManagementService managementService) {
    this.dispatchService = Objects.requireNonNull(dispatchService, "dispatchService must not be null");
    this.managementService = Objects.requireNonNull(managementService, "managementService must not be null");
  }

  @Override
  public long requestNotification(NotificationRequestDto request) {
    Objects.requireNonNull(request, "request must not be null");
    String recipientRef = request.explicitRecipientRefId() != null
        ? "EXPLICIT:" + request.explicitRecipientRefId()
        : request.recipientStrategy().name();
    String dedupKey = NotificationDedupKey.forMessage(
        request.tenantId(),
        request.businessType(),
        request.businessId(),
        request.ruleCode(),
        request.triggerKey(),
        recipientRef);
    String messageNo = "NMSG-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
    try {
      return dispatchService.enqueueIdempotent(
          request.tenantId(),
          messageNo,
          request.category().name(),
          request.businessType(),
          request.businessId(),
          request.ruleCode(),
          request.triggerKey(),
          request.explicitRecipientRefId() != null ? "EXPLICIT" : "CUSTOMER",
          dedupKey);
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to enqueue internal notification", ex);
    }
  }

  @Override
  public List<NotificationDeliveryDto> listDeliveriesByBusiness(
      long tenantId, String businessType, long businessId) {
    try {
      return managementService.listDeliveries(tenantId, null, null, businessType, businessId).stream()
          .map(NotificationDtoAssembler::toDeliveryDto)
          .toList();
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to query deliveries by business", ex);
    }
  }
}
