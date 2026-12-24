package com.company.alop.invoice.application.saga;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.invoice.api.event.InvoiceEventTypes;
import com.company.alop.invoice.application.command.ApplyNotificationDeliveryResultCommand;
import com.company.alop.invoice.application.command.CreateInvoiceEmailDeliveryCommand;
import com.company.alop.invoice.domain.delivery.DeliveryInstruction;
import com.company.alop.invoice.domain.delivery.DeliveryInstructionStatus;
import com.company.alop.invoice.domain.event.InvoiceDeliveryRequestedDomainEvent;
import com.company.alop.invoice.domain.model.InvoiceErrors;
import com.company.alop.invoice.domain.policy.EmailDeliveryPolicy;
import com.company.alop.invoice.domain.repository.DeliveryInstructionRepository;
import com.company.alop.invoice.domain.specification.AutoDeliveryDeduplicationSpecification;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Saga coordinating invoice email delivery instructions and notification result application.
 * Guarantees that email failures/bounces never revert {@code Invoice.status=ISSUED}.
 */
public final class InvoiceEmailDeliverySaga {

  private final DeliveryInstructionRepository repository;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final AutoDeliveryDeduplicationSpecification deduplication = new AutoDeliveryDeduplicationSpecification();

  public record DeliveryCreationOutcome(
      boolean created,
      boolean deduplicated,
      String dedupKey,
      DeliveryInstruction instruction,
      InvoiceDeliveryRequestedDomainEvent event) {}

  public InvoiceEmailDeliverySaga(
      DeliveryInstructionRepository repository,
      LongSupplier idGenerator,
      Clock clock) {
    this.repository = Objects.requireNonNull(repository, "repository");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  public DeliveryCreationOutcome requestDelivery(
      CreateInvoiceEmailDeliveryCommand cmd,
      Set<String> existingAutoDedupKeys,
      int maxRecipients) {
    EmailDeliveryPolicy.validateRecipients(cmd.recipients(), maxRecipients);
    String recipientHash = EmailDeliveryPolicy.computeRecipientSetHash(cmd.recipients());
    String dedupKey = "AUTO_AFTER_ISSUE".equals(cmd.source())
        ? EmailDeliveryPolicy.autoDeliveryDedupKey(cmd.tenantId(), cmd.invoiceId(), recipientHash)
        : null;

    if (dedupKey != null && deduplication.isDuplicate(dedupKey, existingAutoDedupKeys)) {
      return new DeliveryCreationOutcome(false, true, dedupKey, null, null);
    }

    long instructionId = idGenerator.getAsLong();
    var now = clock.instant();
    DeliveryInstruction instruction =
        DeliveryInstruction.created(instructionId, cmd.tenantId(), cmd.invoiceId(), now);
    instruction.queue();
    repository.save(instruction);

    String templateCode = (cmd.templateCode() == null || cmd.templateCode().isBlank())
        ? "INVOICE_EMAIL_DEFAULT"
        : cmd.templateCode().trim();
    InvoiceDeliveryRequestedDomainEvent event = new InvoiceDeliveryRequestedDomainEvent(
        UUID.randomUUID().toString(),
        cmd.tenantId(),
        instructionId,
        cmd.invoiceId(),
        cmd.applicationId(),
        cmd.source() == null ? "MANUAL_RESEND" : cmd.source(),
        templateCode,
        now);
    return new DeliveryCreationOutcome(true, false, dedupKey, instruction, event);
  }

  public Optional<DeliveryInstructionStatus> applyNotificationResult(
      ApplyNotificationDeliveryResultCommand cmd) {
    DeliveryInstruction instruction = repository.findById(cmd.tenantId(), cmd.instructionId())
        .orElseThrow(() -> new BusinessException(InvoiceErrors.INVALID_STATE));
    if (instruction.status() == DeliveryInstructionStatus.QUEUED) {
      instruction.startSending();
    }
    switch (cmd.eventType()) {
      case InvoiceEventTypes.NOTIFICATION_DELIVERY_SENT -> instruction.sent();
      case InvoiceEventTypes.NOTIFICATION_DELIVERY_FAILED,
           InvoiceEventTypes.NOTIFICATION_DELIVERY_BOUNCED -> instruction.fail();
      default -> {
        return Optional.empty();
      }
    }
    repository.save(instruction);
    return Optional.of(instruction.status());
  }
}
