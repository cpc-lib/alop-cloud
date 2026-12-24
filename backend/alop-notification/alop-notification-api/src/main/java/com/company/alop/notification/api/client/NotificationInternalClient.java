package com.company.alop.notification.api.client;

import com.company.alop.notification.api.dto.NotificationDeliveryDto;
import com.company.alop.notification.api.dto.NotificationRequestDto;
import java.util.List;

/**
 * Internal RPC/client contract allowing other bounded contexts to request notifications
 * and inspect delivery outcomes without accessing notification database tables directly.
 */
public interface NotificationInternalClient {

  /**
   * Enqueues a notification idempotently using the tenant-scoped trigger dedup key.
   *
   * @return persistent notification message ID
   */
  long requestNotification(NotificationRequestDto request);

  /**
   * Lists deliveries scoped to the given tenant and business aggregate.
   */
  List<NotificationDeliveryDto> listDeliveriesByBusiness(
      long tenantId, String businessType, long businessId);
}
