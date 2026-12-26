package cc.ivera.alop.notification.domain.specification;

import cc.ivera.alop.notification.api.enums.NotificationCategory;
import cc.ivera.alop.notification.domain.delivery.NotificationDeliveryStatus;

/**
 * Specification ensuring TRANSACTIONAL and LEGAL deliveries never terminate silently
 * without producing a visible IntegrationTask (DOMAIN-SPEC sections 22, 27).
 */
public final class IntegrationTaskRequiredSpecification {

  private IntegrationTaskRequiredSpecification() {}

  public static boolean isSatisfiedBy(
      NotificationCategory category,
      NotificationDeliveryStatus finalStatus,
      boolean hasRemainingFallbackOrRetry) {
    if (category == null || finalStatus == null || hasRemainingFallbackOrRetry) {
      return false;
    }
    boolean terminalFailure = finalStatus == NotificationDeliveryStatus.FAILED
        || finalStatus == NotificationDeliveryStatus.REJECTED
        || finalStatus == NotificationDeliveryStatus.BOUNCED;
    return terminalFailure && category.requiresVisibleEscalationOnFinalFailure();
  }
}
