package com.company.alop.notification.domain.repository;

import com.company.alop.notification.domain.model.NotificationRule;
import java.util.List;

/**
 * Pure domain repository port for notification rules (tenant-isolated).
 */
public interface NotificationRuleRepository {

  List<NotificationRule> findByTenant(long tenantId);

  List<NotificationRule> findActiveByEventType(long tenantId, String businessEventType);

  void save(NotificationRule rule);
}
