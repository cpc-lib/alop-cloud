package com.company.alop.notification.infrastructure.persistence.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.notification.api.enums.FallbackPolicy;
import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.api.enums.RecipientStrategy;
import com.company.alop.notification.domain.dedup.NotificationDedupKey;
import com.company.alop.notification.domain.delivery.NotificationDeliveryStatus;
import com.company.alop.notification.domain.message.NotificationMessageStatus;
import com.company.alop.notification.domain.model.NotificationProviderConfig;
import com.company.alop.notification.domain.model.NotificationRule;
import com.company.alop.notification.domain.recipient.AddressMasker;
import com.company.alop.notification.domain.recipient.RecipientRef;
import com.company.alop.notification.domain.service.MessageClosureEvaluator;
import com.company.alop.notification.domain.specification.NotificationRuleSpecification;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DedupConverterAndIsolationTest {

  @Test
  void dedupKeyAndAddressMaskerNeverExposeRawPii() {
    String rawPhone = "13800138000";
    String rawEmail = "alice.zhang@example.com";
    String maskedPhone = AddressMasker.maskPhone(rawPhone);
    String maskedEmail = AddressMasker.maskEmail(rawEmail);

    assertFalse(maskedPhone.contains("0013"));
    assertFalse(maskedEmail.contains("alice.zhang"));
    assertNotEquals(
        AddressMasker.hashAddress(10L, "SMS", rawPhone),
        AddressMasker.hashAddress(20L, "SMS", rawPhone));

    RecipientRef ref = new RecipientRef(
        "CUSTOMER", 77L, AddressMasker.hashAddress(10L, "SMS", rawPhone), maskedPhone);
    assertFalse(ref.toString().contains(rawPhone));

    String msgKey = NotificationDedupKey.forMessage(
        10L, "AGREEMENT", 123L, "AGREEMENT_EXPIRING", "AGR123:D90", ref.logicalRef());
    assertEquals("10:AGREEMENT:123:AGREEMENT_EXPIRING:AGR123:D90:CUSTOMER:77", msgKey);

    String deliveryKey = NotificationDedupKey.forDelivery(900L, "sms", ref.addressHash(), 3);
    assertTrue(deliveryKey.startsWith("900:SMS:"));
    assertTrue(deliveryKey.endsWith(":3"));
  }

  @Test
  void converterMapsRuleAndEnforcesTenantIsolationAndSecretRef() {
    Map<String, Object> row = Map.ofEntries(
        Map.entry("id", 501L),
        Map.entry("tenant_id", 10L),
        Map.entry("rule_code", "BILL_ISSUED"),
        Map.entry("business_event_type", "billing.bill.issued.v1"),
        Map.entry("category", "TRANSACTIONAL"),
        Map.entry("recipient_strategy", "CUSTOMER_PRIMARY_CONTACT"),
        Map.entry("channel_json", "[\"EMAIL\",\"IN_APP\"]"),
        Map.entry("fallback_policy", "EMAIL_THEN_SMS"),
        Map.entry("quiet_hour_policy", "DEFAULT"),
        Map.entry("priority", 10),
        Map.entry("status", "ACTIVE"),
        Map.entry("version", 2));

    NotificationRule rule = NotificationPersistenceConverter.toRule(row);
    assertEquals(10L, rule.tenantId());
    assertEquals(NotificationCategory.TRANSACTIONAL, rule.category());
    assertEquals(RecipientStrategy.CUSTOMER_PRIMARY_CONTACT, rule.recipientStrategy());
    assertEquals(FallbackPolicy.EMAIL_THEN_SMS, rule.fallbackPolicy());
    assertEquals(List.of(NotificationChannel.EMAIL, NotificationChannel.IN_APP), rule.channels());
    assertTrue(NotificationRuleSpecification.isSatisfiedBy(rule, 10L, "billing.bill.issued.v1"));
    assertFalse(NotificationRuleSpecification.isSatisfiedBy(rule, 99L, "billing.bill.issued.v1"));

    assertThrows(
        IllegalArgumentException.class,
        () -> new NotificationProviderConfig(
            1L, 10L, NotificationChannel.EMAIL,
            NotificationProviderConfig.ProviderMode.TENANT_PROVIDER,
            "smtp-1", "noreply@example.com", "raw-secret-password", null, "ACTIVE", 0));
    assertThrows(
        IllegalArgumentException.class,
        () -> new NotificationProviderConfig(
            1L, 10L, NotificationChannel.EMAIL,
            NotificationProviderConfig.ProviderMode.TENANT_PROVIDER,
            "smtp-1", "noreply@example.com", "secret://CHANGE_ME", null, "ACTIVE", 0));
  }

  @Test
  void messageClosureEvaluatorHandlesAllPartialAndFailedStates() {
    assertEquals(
        NotificationMessageStatus.COMPLETED,
        MessageClosureEvaluator.evaluate(
            List.of(NotificationDeliveryStatus.SENT, NotificationDeliveryStatus.DELIVERED), false));
    assertEquals(
        NotificationMessageStatus.PARTIALLY_COMPLETED,
        MessageClosureEvaluator.evaluate(
            List.of(NotificationDeliveryStatus.SENT, NotificationDeliveryStatus.FAILED), false));
    assertEquals(
        NotificationMessageStatus.FAILED,
        MessageClosureEvaluator.evaluate(
            List.of(NotificationDeliveryStatus.FAILED, NotificationDeliveryStatus.REJECTED), false));
    assertEquals(
        NotificationMessageStatus.PROCESSING,
        MessageClosureEvaluator.evaluate(
            List.of(NotificationDeliveryStatus.FAILED), true));
  }
}
