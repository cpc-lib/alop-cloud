package com.company.alop.notification.domain.repository;

import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.domain.model.NotificationProviderConfig;
import java.util.List;
import java.util.Optional;

/**
 * Pure domain repository port for tenant provider configurations (secret references only).
 */
public interface ProviderConfigRepository {

  List<NotificationProviderConfig> findByTenant(long tenantId);

  Optional<Long> findActiveProviderTenantId(NotificationChannel channel, String providerCode);

  void save(NotificationProviderConfig config);
}
