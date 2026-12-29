package cc.ivera.alop.notification.domain.retry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.notification.api.enums.FallbackPolicy;
import cc.ivera.alop.notification.api.enums.NotificationCategory;
import cc.ivera.alop.notification.api.enums.NotificationChannel;
import cc.ivera.alop.notification.application.saga.NotificationFallbackCoordinator;
import cc.ivera.alop.notification.domain.delivery.NotificationDeliveryStatus;
import cc.ivera.alop.notification.domain.receipt.InvoiceEmailDeliverySemantics;
import cc.ivera.alop.notification.domain.model.ProviderCapability;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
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
  void coordinatorEscalatesTransactionalFinalFailureAndWaitsOnUnknown() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:notif_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         InputStream ddlIn = RetryAndDeliverySemanticsTest.class
             .getResourceAsStream("/db/extensions/V100__durable_saga_tables.sql")) {
      for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    Clock clock = Clock.fixed(Instant.parse("2026-12-29T00:00:00Z"), ZoneOffset.UTC);
    JdbcSagaStore store = new JdbcSagaStore(new AtomicLong(9500L)::incrementAndGet, clock);
    List<String> alerts = new ArrayList<>();
    List<String> actions = new ArrayList<>();
    DurableSagaExecutor executor = new DurableSagaExecutor(
        store, new SagaRetryPolicy(10, 3), (saga, reason) -> alerts.add(reason), clock);
    NotificationFallbackCoordinator coordinator = new NotificationFallbackCoordinator(
        ds, store, executor,
        new NotificationFallbackCoordinator.FallbackActionPort() {
          @Override
          public void onTriggerFallback(long tenantId, String deliveryKey, NotificationChannel fallbackChannel, String reasonCode) {
            actions.add("FALLBACK:" + fallbackChannel.name());
          }

          @Override
          public void onCreateIntegrationTask(long tenantId, String deliveryKey, String reasonCode) {
            actions.add("ESCALATE:" + deliveryKey);
          }
        });

    NotificationFallbackCoordinator.CoordinationPlan uncertain = coordinator.coordinateDelivery(
        10L, "dlv-unknown",
        FallbackPolicy.SMS_THEN_EMAIL, NotificationCategory.LEGAL,
        NotificationChannel.SMS, NotificationDeliveryStatus.SENDING, true, 0, "TIMEOUT");
    assertEquals(NotificationFallbackCoordinator.NextActionType.WAIT_FOR_RECEIPT, uncertain.action());
    assertEquals(SagaStatus.MANUAL_INTERVENTION, coordinator.findSaga(10L, "dlv-unknown").orElseThrow().status());

    NotificationFallbackCoordinator.CoordinationPlan retry = coordinator.coordinateDelivery(
        10L, "dlv-retry",
        FallbackPolicy.NONE, NotificationCategory.TRANSACTIONAL,
        NotificationChannel.EMAIL, NotificationDeliveryStatus.RETRY_WAIT, false, 1, "SMTP_TEMP_ERROR");
    assertEquals(NotificationFallbackCoordinator.NextActionType.SCHEDULE_RETRY, retry.action());
    assertEquals(Duration.ofMinutes(5), retry.retryDelay());
    assertEquals(SagaStatus.RETRY_WAIT, coordinator.findSaga(10L, "dlv-retry").orElseThrow().status());

    NotificationFallbackCoordinator.CoordinationPlan fallback = coordinator.coordinateDelivery(
        10L, "dlv-fallback",
        FallbackPolicy.SMS_THEN_EMAIL, NotificationCategory.TRANSACTIONAL,
        NotificationChannel.SMS, NotificationDeliveryStatus.FAILED, false, 4, "SMS_PERM_ERROR");
    assertEquals(NotificationFallbackCoordinator.NextActionType.TRIGGER_FALLBACK, fallback.action());
    assertEquals(NotificationChannel.EMAIL, fallback.fallbackChannel());
    assertEquals(SagaStatus.COMPLETED, coordinator.findSaga(10L, "dlv-fallback").orElseThrow().status());
    assertTrue(actions.contains("FALLBACK:EMAIL"));

    NotificationFallbackCoordinator.CoordinationPlan escalate = coordinator.coordinateDelivery(
        10L, "dlv-escalate",
        FallbackPolicy.NONE, NotificationCategory.TRANSACTIONAL,
        NotificationChannel.EMAIL, NotificationDeliveryStatus.FAILED, false, 4, "SMTP_PERM_ERROR");
    assertEquals(NotificationFallbackCoordinator.NextActionType.CREATE_INTEGRATION_TASK, escalate.action());
    assertEquals(SagaStatus.MANUAL_INTERVENTION, coordinator.findSaga(10L, "dlv-escalate").orElseThrow().status());
    assertTrue(actions.contains("ESCALATE:dlv-escalate"));
    assertEquals(2, alerts.size());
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
