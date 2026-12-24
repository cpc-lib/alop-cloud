package com.company.alop.invoice.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.invoice.api.dto.DeliveryInstructionDto;
import com.company.alop.invoice.application.assembler.InvoiceDtoAssembler;
import com.company.alop.invoice.application.service.InvoiceService;
import com.company.alop.invoice.domain.application.DeliveryMode;
import com.company.alop.invoice.domain.application.InvoiceApplicationRecord;
import com.company.alop.invoice.domain.invoice.Invoice;
import com.company.alop.invoice.domain.redflush.RedFlushApplication;
import com.company.alop.invoice.domain.relation.InvoiceRelation;
import com.company.alop.invoice.domain.relation.InvoiceRelationType;
import com.company.alop.invoice.infrastructure.persistence.converter.InvoicePersistenceConverter;
import com.company.alop.invoice.infrastructure.persistence.repository.InMemoryInvoiceRepositories;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class InvoicePersistenceConverterAndIsolationTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void convertersRoundTripDomainAggregatesLosslessly() {
    InvoiceApplicationRecord app = InvoiceApplicationRecord.draft(
        1L, 10L, "APP-RT-1", 20L, "NORMAL", "Test Title",
        new BigDecimal("123.45"), DeliveryMode.EMAIL_AUTO_AFTER_ISSUE, List.of());
    app.submit(NOW);
    var appRoundTrip = InvoicePersistenceConverter.toDomain(
        InvoicePersistenceConverter.toEntity(app), List.of());
    assertEquals(app.id(), appRoundTrip.id());
    assertEquals(app.status(), appRoundTrip.status());
    assertEquals(app.deliveryMode(), appRoundTrip.deliveryMode());
    assertEquals(app.submittedAt(), appRoundTrip.submittedAt());

    InvoiceRelation rel = new InvoiceRelation(2L, 10L, 100L, 200L, InvoiceRelationType.RED_FLUSH, NOW);
    var relRoundTrip = InvoicePersistenceConverter.toDomain(InvoicePersistenceConverter.toEntity(rel));
    assertEquals(rel, relRoundTrip);

    RedFlushApplication rf = RedFlushApplication.draft(3L, 10L, 100L, "Duplicate", NOW);
    rf.submit();
    var rfRoundTrip = InvoicePersistenceConverter.toDomain(InvoicePersistenceConverter.toEntity(rf));
    assertEquals(rf.status(), rfRoundTrip.status());
    assertEquals(rf.reason(), rfRoundTrip.reason());
  }

  @Test
  void repositoriesEnforceStrictTenantIsolation() {
    InMemoryInvoiceRepositories.Invoices invoices = new InMemoryInvoiceRepositories.Invoices();
    Invoice tenantAInvoice = Invoice.draft(1L, 100L, "APP-A", new BigDecimal("50.00"));
    invoices.save(tenantAInvoice);

    assertTrue(invoices.findById(100L, 1L).isPresent());
    assertTrue(invoices.findById(200L, 1L).isEmpty());
  }

  @Test
  void assemblerMasksRecipientEmailAddresses() {
    var view = new InvoiceService.DeliveryInstructionView(
        11L, 10L, 100L, 20L, "MANUAL_SEND", "ADMIN_CONSOLE", "DEFAULT", "PENDING", NOW, null, 0);
    var detail = new InvoiceService.DeliveryInstructionDetail(
        view, "INV-1", 500L, null,
        List.of(new InvoiceService.EmailRecipientCmd("to", "finance@acme.com", "Finance Team")));

    DeliveryInstructionDto dto = InvoiceDtoAssembler.toDto(detail);
    assertEquals(1, dto.recipients().size());
    assertEquals("TO", dto.recipients().get(0).recipientType());
    assertEquals("f***@acme.com", dto.recipients().get(0).maskedEmail());
  }
}
