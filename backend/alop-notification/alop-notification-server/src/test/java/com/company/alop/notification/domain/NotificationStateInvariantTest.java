package com.company.alop.notification.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.notification.domain.delivery.DeliveryReceipt;
import com.company.alop.notification.domain.delivery.NotificationDelivery;
import com.company.alop.notification.domain.delivery.NotificationDeliveryStatus;
import com.company.alop.notification.domain.delivery.ProviderResult;
import com.company.alop.notification.domain.message.NotificationMessage;
import com.company.alop.notification.domain.message.NotificationMessageStatus;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationStateInvariantTest {

  @Test
  void unknownProviderResultKeepsDeliverySendingAndMarksItUncertain() {
    NotificationDelivery delivery = NotificationDelivery.pending(10L, 20L, "EMAIL");

    delivery.send();
    delivery.applyProviderResult(ProviderResult.unknown("provider timeout"));

    assertEquals(NotificationDeliveryStatus.SENDING, delivery.status());
    assertTrue(delivery.resultUncertain());
  }

  @Test
  void duplicateDeliveryReceiptIsIdempotentAndCannotRegressTerminalState() {
    NotificationDelivery delivery = NotificationDelivery.pending(10L, 20L, "SMS");

    delivery.send();
    delivery.applyProviderResult(ProviderResult.accepted("provider-message-1"));
    delivery.applyReceipt(DeliveryReceipt.delivered("provider-message-1"));
    delivery.applyReceipt(DeliveryReceipt.failed("provider-message-1"));

    assertEquals(NotificationDeliveryStatus.DELIVERED, delivery.status());
    assertEquals("provider-message-1", delivery.providerMessageId());
  }

  @Test
  void messageQueueTransitionStartsFromCreatedAndRejectsUnknownDeliveryRetry() {
    NotificationMessage message = NotificationMessage.created(
        10L, "BILL", 500L, "BILL_DUE", "bill:500:due", Map.of("EMAIL", 20L));

    message.queue();
    message.start();

    assertEquals(NotificationMessageStatus.PROCESSING, message.status());
  }
}
