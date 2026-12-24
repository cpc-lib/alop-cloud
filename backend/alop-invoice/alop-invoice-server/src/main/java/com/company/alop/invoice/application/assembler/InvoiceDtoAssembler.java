package com.company.alop.invoice.application.assembler;

import com.company.alop.invoice.api.dto.DeliveryInstructionDto;
import com.company.alop.invoice.api.dto.DeliveryRecipientDto;
import com.company.alop.invoice.api.dto.InvoiceApplicationSummaryDto;
import com.company.alop.invoice.api.dto.InvoiceSummaryDto;
import com.company.alop.invoice.api.dto.RedFlushSummaryDto;
import com.company.alop.invoice.api.event.InvoiceDeliveryRequestedEvent;
import com.company.alop.invoice.api.event.InvoiceIssuedEvent;
import com.company.alop.invoice.api.event.InvoiceRedFlushedEvent;
import com.company.alop.invoice.application.service.InvoiceService;
import com.company.alop.invoice.domain.application.InvoiceApplicationRecord;
import com.company.alop.invoice.domain.delivery.DeliveryInstruction;
import com.company.alop.invoice.domain.event.InvoiceDeliveryRequestedDomainEvent;
import com.company.alop.invoice.domain.event.InvoiceIssuedDomainEvent;
import com.company.alop.invoice.domain.event.InvoiceRedFlushedDomainEvent;
import com.company.alop.invoice.domain.policy.EmailDeliveryPolicy;
import com.company.alop.invoice.domain.redflush.RedFlushApplication;
import java.util.List;

/** Stateless assembler converting domain models and views into API DTOs and integration events. */
public final class InvoiceDtoAssembler {

  private InvoiceDtoAssembler() {}

  public static InvoiceApplicationSummaryDto toSummaryDto(InvoiceApplicationRecord app) {
    return new InvoiceApplicationSummaryDto(
        app.id(),
        app.tenantId(),
        app.applicationNo(),
        app.customerId(),
        app.invoiceType(),
        app.title(),
        app.requestedAmount(),
        app.status(),
        app.providerRequestNo(),
        app.submittedAt(),
        app.version());
  }

  public static RedFlushSummaryDto toSummaryDto(RedFlushApplication app) {
    return new RedFlushSummaryDto(
        app.id(),
        app.tenantId(),
        app.originalInvoiceId(),
        app.redInvoiceId(),
        app.redInvoiceNo(),
        app.providerRequestNo(),
        app.status().name(),
        app.reason(),
        app.requestedAt(),
        app.version());
  }

  public static DeliveryInstructionDto toDto(InvoiceService.DeliveryInstructionDetail detail) {
    InvoiceService.DeliveryInstructionView view = detail.instruction();
    List<DeliveryRecipientDto> maskedRecipients = detail.recipients() == null
        ? List.of()
        : detail.recipients().stream()
            .map(r -> new DeliveryRecipientDto(
                EmailDeliveryPolicy.normalizeRole(r.type()),
                EmailDeliveryPolicy.maskEmail(r.email()),
                r.displayName()))
            .toList();
    return new DeliveryInstructionDto(
        view.instructionId(),
        view.tenantId(),
        view.invoiceId(),
        view.applicationId(),
        view.deliveryType(),
        view.source(),
        null,
        view.templateCode(),
        view.status(),
        view.requestedAt(),
        view.sentAt(),
        maskedRecipients,
        view.version());
  }

  public static DeliveryInstructionDto toDto(
      DeliveryInstruction instruction,
      long applicationId,
      String deliveryType,
      String source,
      Long parentInstructionId,
      String templateCode,
      List<DeliveryRecipientDto> maskedRecipients) {
    return new DeliveryInstructionDto(
        instruction.id(),
        instruction.tenantId(),
        instruction.invoiceId(),
        applicationId,
        deliveryType,
        source,
        parentInstructionId,
        templateCode,
        instruction.status().name(),
        instruction.requestedAt(),
        null,
        maskedRecipients == null ? List.of() : List.copyOf(maskedRecipients),
        0);
  }

  public static InvoiceSummaryDto toSummaryDto(
      long invoiceId,
      long tenantId,
      String invoiceNo,
      long applicationId,
      String invoiceType,
      com.company.alop.invoice.api.enums.InvoiceStatus status,
      java.math.BigDecimal amount,
      java.math.BigDecimal taxAmount,
      String provider,
      Long pdfFileId,
      Long ofdFileId,
      java.time.Instant issuedAt,
      int version) {
    return new InvoiceSummaryDto(
        invoiceId, tenantId, invoiceNo, applicationId, invoiceType, status,
        amount, taxAmount, provider, pdfFileId, ofdFileId, issuedAt, version);
  }

  public static InvoiceIssuedEvent toIntegrationEvent(InvoiceIssuedDomainEvent event) {
    return new InvoiceIssuedEvent(
        event.eventId(), event.tenantId(), event.invoiceId(), event.applicationId(),
        event.invoiceNo(), event.invoiceType(), event.amount(), event.taxAmount(), event.occurredAt());
  }

  public static InvoiceRedFlushedEvent toIntegrationEvent(InvoiceRedFlushedDomainEvent event) {
    return new InvoiceRedFlushedEvent(
        event.eventId(), event.tenantId(), event.originalInvoiceId(),
        event.redInvoiceId(), event.redInvoiceNo(), event.reason(), event.occurredAt());
  }

  public static InvoiceDeliveryRequestedEvent toIntegrationEvent(InvoiceDeliveryRequestedDomainEvent event) {
    return new InvoiceDeliveryRequestedEvent(
        event.eventId(), event.tenantId(), event.instructionId(), event.invoiceId(),
        event.applicationId(), event.source(), event.templateCode(), event.occurredAt());
  }
}
