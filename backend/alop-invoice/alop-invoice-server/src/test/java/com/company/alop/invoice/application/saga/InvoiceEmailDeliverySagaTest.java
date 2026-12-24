package com.company.alop.invoice.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.invoice.api.enums.InvoiceStatus;
import com.company.alop.invoice.api.event.InvoiceDeliveryRequestedEvent;
import com.company.alop.invoice.api.event.InvoiceEventTypes;
import com.company.alop.invoice.application.assembler.InvoiceDtoAssembler;
import com.company.alop.invoice.application.command.CreateInvoiceEmailDeliveryCommand;
import com.company.alop.invoice.domain.delivery.DeliveryInstructionStatus;
import com.company.alop.invoice.domain.invoice.Invoice;
import com.company.alop.invoice.domain.policy.EmailDeliveryPolicy;
import com.company.alop.invoice.domain.policy.EmailDeliveryPolicy.RecipientEntry;
import com.company.alop.invoice.infrastructure.mq.InvoiceOutboxEventPublisher;
import com.company.alop.invoice.infrastructure.persistence.repository.InMemoryInvoiceRepositories;
import com.company.alop.invoice.interfaces.mq.NotificationDeliveryResultHandler;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class InvoiceEmailDeliverySagaTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void autoDeliveryIsDeduplicatedAndManualResendCreatesNewInstruction() {
    InMemoryInvoiceRepositories.Deliveries repo = new InMemoryInvoiceRepositories.Deliveries();
    AtomicLong ids = new AtomicLong(1000L);
    InvoiceEmailDeliverySaga saga =
        new InvoiceEmailDeliverySaga(repo, ids::incrementAndGet, Clock.fixed(NOW, ZoneOffset.UTC));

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
  void notificationFailureOrBounceNeverChangesIssuedInvoiceStatus() {
    InMemoryInvoiceRepositories.Deliveries repo = new InMemoryInvoiceRepositories.Deliveries();
    AtomicLong ids = new AtomicLong(2000L);
    InvoiceEmailDeliverySaga saga =
        new InvoiceEmailDeliverySaga(repo, ids::incrementAndGet, Clock.fixed(NOW, ZoneOffset.UTC));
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
