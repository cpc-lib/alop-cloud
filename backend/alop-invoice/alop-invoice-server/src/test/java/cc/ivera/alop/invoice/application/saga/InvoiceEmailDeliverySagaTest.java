package cc.ivera.alop.invoice.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.invoice.api.enums.InvoiceStatus;
import cc.ivera.alop.invoice.api.event.InvoiceDeliveryRequestedEvent;
import cc.ivera.alop.invoice.api.event.InvoiceEventTypes;
import cc.ivera.alop.invoice.application.assembler.InvoiceDtoAssembler;
import cc.ivera.alop.invoice.application.command.CreateInvoiceEmailDeliveryCommand;
import cc.ivera.alop.invoice.domain.delivery.DeliveryInstructionStatus;
import cc.ivera.alop.invoice.domain.invoice.Invoice;
import cc.ivera.alop.invoice.domain.policy.EmailDeliveryPolicy;
import cc.ivera.alop.invoice.domain.policy.EmailDeliveryPolicy.RecipientEntry;
import cc.ivera.alop.invoice.infrastructure.mq.InvoiceOutboxEventPublisher;
import cc.ivera.alop.invoice.infrastructure.persistence.repository.InMemoryInvoiceRepositories;
import cc.ivera.alop.invoice.interfaces.mq.NotificationDeliveryResultHandler;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class InvoiceEmailDeliverySagaTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  private static InvoiceEmailDeliverySaga newDeliverySaga(
      InMemoryInvoiceRepositories.Deliveries repo, AtomicLong ids) throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:inv_del_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (InputStream in = InvoiceEmailDeliverySagaTest.class
            .getResourceAsStream("/db/extensions/V102__durable_saga_tables.sql");
         Connection conn = ds.getConnection();
         Statement st = conn.createStatement()) {
      for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    JdbcSagaStore store = new JdbcSagaStore(ids::incrementAndGet, clock);
    DurableSagaExecutor executor =
        new DurableSagaExecutor(store, SagaRetryPolicy.defaults(), SagaAlertSink.noop(), clock);
    return new InvoiceEmailDeliverySaga(repo, ids::incrementAndGet, clock, ds, store, executor);
  }

  @Test
  void autoDeliveryIsDeduplicatedAndManualResendCreatesNewInstruction() throws Exception {
    InMemoryInvoiceRepositories.Deliveries repo = new InMemoryInvoiceRepositories.Deliveries();
    AtomicLong ids = new AtomicLong(1000L);
    InvoiceEmailDeliverySaga saga = newDeliverySaga(repo, ids);

    List<RecipientEntry> recipients = List.of(new RecipientEntry("to", "alice@example.com"));
    Set<String> dedupKeys = new HashSet<>();

    CreateInvoiceEmailDeliveryCommand autoCmd = new CreateInvoiceEmailDeliveryCommand(
        1L, 10L, 20L, "AUTO_AFTER_ISSUE", null, "INVOICE_EMAIL_DEFAULT", recipients, 99L);

    var first = saga.requestDelivery(autoCmd, dedupKeys, 10);
    assertTrue(first.created());
    assertFalse(first.deduplicated());
    dedupKeys.add(first.dedupKey());

    var duplicate = saga.requestDelivery(autoCmd, dedupKeys, 10);
    assertFalse(duplicate.created());
    assertTrue(duplicate.deduplicated());

    CreateInvoiceEmailDeliveryCommand manualCmd = new CreateInvoiceEmailDeliveryCommand(
        1L, 10L, 20L, "MANUAL_RESEND", first.instruction().id(), "INVOICE_EMAIL_DEFAULT", recipients, 99L);
    var resend = saga.requestDelivery(manualCmd, dedupKeys, 10);
    assertTrue(resend.created());
    assertEquals(2, repo.findByInvoiceId(1L, 10L).size());

    InvoiceDeliveryRequestedEvent event = InvoiceDtoAssembler.toIntegrationEvent(resend.event());
    var envelope = new InvoiceOutboxEventPublisher().buildDeliveryRequested(event);
    assertEquals(InvoiceEventTypes.INVOICE_DELIVERY_REQUESTED, envelope.eventType());
    assertFalse(envelope.payload().containsKey("pdfBytes"));
    assertFalse(envelope.payload().containsKey("ofdBytes"));
    assertFalse(envelope.payload().containsKey("presignedUrl"));
  }

  @Test
  void notificationFailureOrBounceNeverChangesIssuedInvoiceStatus() throws Exception {
    InMemoryInvoiceRepositories.Deliveries repo = new InMemoryInvoiceRepositories.Deliveries();
    AtomicLong ids = new AtomicLong(2000L);
    InvoiceEmailDeliverySaga saga = newDeliverySaga(repo, ids);
    NotificationDeliveryResultHandler handler = new NotificationDeliveryResultHandler(saga);

    Invoice invoice = Invoice.draft(10L, 1L, "APP-1", new BigDecimal("200.00"));
    invoice.submit();
    invoice.approve();
    invoice.requestIssue();
    invoice.providerSuccess("INV-001");

    var created = saga.requestDelivery(
        new CreateInvoiceEmailDeliveryCommand(
            1L, invoice.id(), 20L, "AUTO_AFTER_ISSUE", null, "DEFAULT",
            List.of(new RecipientEntry("TO", "bob@example.com")), 1L),
        Set.of(), 10);

    var bounced = handler.handle(
        1L, created.instruction().id(), InvoiceEventTypes.NOTIFICATION_DELIVERY_BOUNCED, "mailbox full", NOW);
    assertEquals(DeliveryInstructionStatus.FAILED, bounced.orElseThrow());
    assertEquals(InvoiceStatus.ISSUED, invoice.status());
  }

  @Test
  void policyMasksEmailsAndEnforcesMaxRecipients() {
    assertEquals("a***@example.com", EmailDeliveryPolicy.maskEmail("alice@example.com"));
    assertEquals("***", EmailDeliveryPolicy.maskEmail("invalid"));
    assertThrows(BusinessException.class,
        () -> EmailDeliveryPolicy.validateRecipients(
            List.of(new RecipientEntry("TO", "a@b.com"), new RecipientEntry("CC", "c@d.com")), 1));
    assertThrows(BusinessException.class,
        () -> EmailDeliveryPolicy.validateRecipients(
            List.of(new RecipientEntry("INVALID", "a@b.com")), 10));
  }
}
