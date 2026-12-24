package com.company.alop.notification.domain.repository;

import com.company.alop.notification.domain.delivery.NotificationDelivery;
import java.util.List;
import java.util.Optional;

/**
 * Pure domain repository port for channel deliveries (tenant-isolated).
 */
public interface NotificationDeliveryRepository {

  Optional<NotificationDelivery> findById(long tenantId, long deliveryId);

  List<NotificationDelivery> findByFilter(
      long tenantId, String status, String channel, String businessType, Long businessId);
}
