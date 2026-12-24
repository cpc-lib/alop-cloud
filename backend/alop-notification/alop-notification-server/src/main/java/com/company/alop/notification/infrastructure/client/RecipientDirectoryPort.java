package com.company.alop.notification.infrastructure.client;

import com.company.alop.notification.api.enums.RecipientStrategy;
import com.company.alop.notification.domain.recipient.RecipientRef;
import java.util.List;

/**
 * Anticorruption port resolving recipient references from Customer, Agreement, or Internal
 * services without reading foreign database tables directly.
 */
@FunctionalInterface
public interface RecipientDirectoryPort {

  List<RecipientRef> resolve(
      long tenantId,
      RecipientStrategy strategy,
      String businessType,
      long businessId,
      Long explicitRecipientRefId);

  static RecipientDirectoryPort unconfigured() {
    return (tenantId, strategy, businessType, businessId, explicitRefId) -> List.of();
  }
}
