package com.company.alop.notification.domain.repository;

import java.util.Optional;

/**
 * Pure domain repository port for idempotent logical notification messages.
 */
public interface NotificationMessageRepository {

  Optional<Long> findIdByDedupKey(long tenantId, String dedupKey);
}
