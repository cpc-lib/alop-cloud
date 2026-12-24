package com.company.alop.notification.domain.repository;

import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.domain.template.NotificationTemplate;
import java.util.Optional;

/**
 * Pure domain repository port for versioned notification templates (tenant-isolated).
 */
public interface NotificationTemplateRepository {

  Optional<NotificationTemplate> findLatestActive(long tenantId, String templateCode, NotificationChannel channel);

  int nextVersionNo(long tenantId, String templateCode, NotificationChannel channel);

  void save(NotificationTemplate template);
}
