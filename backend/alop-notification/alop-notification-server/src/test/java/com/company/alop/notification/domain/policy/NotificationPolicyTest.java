package com.company.alop.notification.domain.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.notification.api.enums.FallbackPolicy;
import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.domain.delivery.NotificationDeliveryStatus;
import com.company.alop.notification.domain.preference.RecipientPreference;
import com.company.alop.notification.domain.preference.RecipientSuppression;
import com.company.alop.notification.domain.service.NotificationDispatchPolicyService;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class NotificationPolicyTest {

  private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

  @Test
  void quietHoursDeferMarketingAndDefaultTransactionalButAllowLegalBypass() {
    QuietHourPolicy policy = QuietHourPolicy.defaultPolicy();
    // 23:30 Asia/Shanghai == 15:30 UTC
    Instant lateNight = Instant.parse("2026-12-23T15:30:00Z");

    assertTrue(policy.isWithinQuietHours(lateNight, SHANGHAI));
    assertTrue(policy.shouldDefer(NotificationCategory.MARKETING, lateNight, SHANGHAI));
    assertTrue(policy.shouldDefer(NotificationCategory.TRANSACTIONAL, lateNight, SHANGHAI));
    assertFalse(policy.shouldDefer(NotificationCategory.LEGAL, lateNight, SHANGHAI));

    Instant nextAllowed = policy.nextAllowedInstant(lateNight, SHANGHAI);
    // 08:00 next day Asia/Shanghai == 00:00 UTC next day
    assertEquals(Instant.parse("2026-12-24T00:00:00Z"), nextAllowed);

    QuietHourPolicy override = QuietHourPolicy.fromCode("OVERRIDE_TRANSACTIONAL");
    assertFalse(override.shouldDefer(NotificationCategory.TRANSACTIONAL, lateNight, SHANGHAI));
    assertTrue(override.shouldDefer(NotificationCategory.MARKETING, lateNight, SHANGHAI));
  }

  @Test
  void marketingOptOutNeverBlocksLegalOrTransactionalNotifications() {
    RecipientPreference pref = new RecipientPreference(
        10L, "CUSTOMER", 99L, false, false, true, true, NotificationChannel.EMAIL, 0);
    NotificationDispatchPolicyService svc = new NotificationDispatchPolicyService();
    Instant noonUtc = Instant.parse("2026-12-23T04:00:00Z");

    assertEquals(
        NotificationDispatchPolicyService.Decision.SUPPRESS,
        svc.evaluate(NotificationCategory.MARKETING, NotificationChannel.EMAIL, pref, null, null, noonUtc, SHANGHAI));
    assertEquals(
        NotificationDispatchPolicyService.Decision.SEND,
        svc.evaluate(NotificationCategory.TRANSACTIONAL, NotificationChannel.EMAIL, pref, null, null, noonUtc, SHANGHAI));
    assertEquals(
        NotificationDispatchPolicyService.Decision.SEND,
        svc.evaluate(NotificationCategory.LEGAL, NotificationChannel.SMS, pref, null, null, noonUtc, SHANGHAI));

    RecipientSuppression bounced = new RecipientSuppression(
        10L, NotificationChannel.EMAIL, "hash123", "BOUNCED", true, null);
    assertEquals(
        NotificationDispatchPolicyService.Decision.SUPPRESS,
        svc.evaluate(NotificationCategory.TRANSACTIONAL, NotificationChannel.EMAIL, pref, bounced, null, noonUtc, SHANGHAI));
  }

  @Test
  void fallbackForbiddenWhenResultUncertainOrNotFinalFailure() {
    assertEquals(
        Optional.empty(),
        FallbackPolicyEvaluator.nextFallbackChannel(
            FallbackPolicy.SMS_THEN_EMAIL,
            NotificationChannel.SMS,
            NotificationDeliveryStatus.SENDING,
            true));
    assertEquals(
        Optional.empty(),
        FallbackPolicyEvaluator.nextFallbackChannel(
            FallbackPolicy.SMS_THEN_EMAIL,
            NotificationChannel.SMS,
            NotificationDeliveryStatus.FAILED,
            true));
    assertEquals(
        Optional.of(NotificationChannel.EMAIL),
        FallbackPolicyEvaluator.nextFallbackChannel(
            FallbackPolicy.SMS_THEN_EMAIL,
            NotificationChannel.SMS,
            NotificationDeliveryStatus.FAILED,
            false));
    assertEquals(
        Optional.of(NotificationChannel.SMS),
        FallbackPolicyEvaluator.nextFallbackChannel(
            FallbackPolicy.EMAIL_THEN_SMS,
            NotificationChannel.EMAIL,
            NotificationDeliveryStatus.REJECTED,
            false));
  }
}
