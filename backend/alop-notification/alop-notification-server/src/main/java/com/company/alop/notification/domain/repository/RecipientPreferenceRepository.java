package com.company.alop.notification.domain.repository;

import com.company.alop.notification.domain.preference.RecipientPreference;
import java.util.Optional;

/**
 * Pure domain repository port for recipient notification preferences (tenant-isolated).
 */
public interface RecipientPreferenceRepository {

  Optional<RecipientPreference> find(long tenantId, String subjectType, long subjectId);

  RecipientPreference save(RecipientPreference preference);
}
