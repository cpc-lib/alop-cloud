package com.company.alop.notification.domain.retry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.notification.api.enums.FallbackPolicy;
import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.application.saga.NotificationFallbackCoordinator;
import com.company.alop.notification.domain.delivery.NotificationDeliveryStatus;
import com.company.alop.notification.domain.receipt.InvoiceEmailDeliverySemantics;
import com.company.alop.notification.domain.model.ProviderCapability;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class RetryAndDeliverySemanticsTest {

  @Test
  void retryPolicyFollowsSpecBackoffAndRejectsNonRetryableAndUncertain() {
    assertEquals(4, RetryPolicy.maxRetries());
    assertEquals(Duration.ofMinutes(1), RetryPolicy.nextBackoff(1));
    assertEquals(Duration.ofMinutes(5), RetryPolicy.nextBackoff(2));
    assertEquals(Duration.ofMinutes(30), RetryPolicy.nextBackoff(3));
    assertEquals(Duration.ofHours(2), RetryPolicy.nextBackoff(4));

    assertTrue(RetryPolicy.canRetry(0, "PROVIDER_5XX", false));
    assertFalse(RetryPolicy.canRetry(4, "PROVIDER_5XX", false));
    assertFalse(RetryPolicy.canRetry(0, "INVALID_ADDRESS", false));
    assertFalse(RetryPolicy.canRetry(0, "UNSUBSCRIBED", false));
    assertFalse(RetryPolicy.canRetry(0, "TEMPLATE_INVALID", false));
    assertFalse(RetryPolicy.canRetry(0, "TIMEOUT", true));

    assertTrue(RetryPolicy.requiresIntegrationTaskOnFinalFailure(NotificationCategory.TRANSACTIONAL));
    assertTrue(RetryPolicy.requiresIntegrationTaskOnFinalFailure(NotificationCategory.LEGAL));
    assertFalse(RetryPolicy.requiresIntegrationTaskOnFinalFailure(NotificationCategory.MARKETING));
  }

  @Test
  void coordinatorEscalatesTransactionalFinalFailureAndWaitsOnUnknown() {
    NotificationFallbackCoordinator coordinator = new NotificationFallbackCoordinator();

    NotificationFallbackCoordinator.CoordinationPlan uncertain = coordinator.planNextStep(
        FallbackPolicy.SMS_THEN_EMAIL, NotificationCategory.LEGAL,
        NotificationChannel.SMS, NotificationDeliveryStatus.SENDING, true, 0, "TIMEOUT");
    assertEquals(NotificationFallbackCoordinator.NextActionType.WAIT_FOR_RECEIPT, uncertain.action());

    NotificationFallbackCoordinator.CoordinationPlan retry = coordinator.planNextStep(
        FallbackPolicy.NONE, NotificationCategory.TRANSACTIONAL,
        NotificationChannel.EMAIL, NotificationDeliveryStatus.RETRY_WAIT, false, 1, "SMTP_TEMP_ERROR");
    assertEquals(NotificationFallbackCoordinator.NextActionType.SCHEDULE_RETRY, retry.action());
    assertEquals(Duration.ofMinutes(5), retry.retryDelay());

    NotificationFallbackCoordinator.CoordinationPlan escalate = coordinator.planNextStep(
        FallbackPolicy.NONE, NotificationCategory.TRANSACTIONAL,
        NotificationChannel.EMAIL, NotificationDeliveryStatus.FAILED, false, 4, "SMTP_PERM_ERROR");
    assertEquals(NotificationFallbackCoordinator.NextActionType.CREATE_INTEGRATION_TASK, escalate.action());
  }

  @Test
  void smtpAcceptanceNeverClaimsDeliveredWithoutReceiptCapability() {
    ProviderCapability smtp = ProviderCapability.smtpRelayDefault();
    ProviderCapability emailApi = ProviderCapability.emailApiWithReceipts();

    assertEquals(NotificationDeliveryStatus.SENT, InvoiceEmailDeliverySemantics.statusAfterProviderAccepted(smtp));
    assertEquals(NotificationDeliveryStatus.SENT, InvoiceEmailDeliverySemantics.statusAfterProviderAccepted(emailApi));

    // SMTP relay without deliveryReceipt capability MUST remain SENT even if callback says DELIVERED.
    assertEquals(
        NotificationDeliveryStatus.SENT,
        InvoiceEmailDeliverySemantics.resolveReceiptStatus(NotificationDeliveryStatus.SENT, smtp, "DELIVERED"));

    // Receipt-capable provider transitions SENT -> DELIVERED and handles BOUNCE.
    assertEquals(
        NotificationDeliveryStatus.DELIVERED,
        InvoiceEmailDeliverySemantics.resolveReceiptStatus(NotificationDeliveryStatus.SENT, emailApi, "DELIVERED"));
    assertEquals(
        NotificationDeliveryStatus.BOUNCED,
        InvoiceEmailDeliverySemantics.resolveReceiptStatus(NotificationDeliveryStatus.SENT, emailApi, "BOUNCE"));
  }
}
