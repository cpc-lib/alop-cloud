package com.company.alop.invoice.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.invoice.api.enums.InvoiceStatus;
import com.company.alop.invoice.domain.delivery.DeliveryInstruction;
import com.company.alop.invoice.domain.delivery.DeliveryInstructionStatus;
import com.company.alop.invoice.domain.invoice.Invoice;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class InvoiceDomainInvariantTest {

  @Test
  void invoiceUnknownMustBeQueriedBeforeItCanBecomeIssued() {
    Invoice invoice = Invoice.draft(1L, 10L, "INV-APP-1", new BigDecimal("100.00"));
    invoice.submit();
    invoice.approve();
    invoice.requestIssue();
    invoice.providerUnknown();

    assertEquals(InvoiceStatus.UNKNOWN, invoice.status());
    assertThrows(BusinessException.class, invoice::requestIssue);
    invoice.querySuccess();
    assertEquals(InvoiceStatus.ISSUED, invoice.status());
  }

  @Test
  void redFlushChangesTheInvoiceLifecycleButNeverItsIssuedAmount() {
    Invoice invoice = issuedInvoice();
    BigDecimal issuedAmount = invoice.amount();

    invoice.requestRedFlush();
    invoice.redSuccess();

    assertEquals(InvoiceStatus.RED_FLUSHED, invoice.status());
    assertEquals(issuedAmount, invoice.amount());
  }

  @Test
  void deliveryFailureDoesNotChangeIssuedInvoiceFact() {
    Invoice invoice = issuedInvoice();
    DeliveryInstruction instruction = DeliveryInstruction.created(11L, 10L, invoice.id(), Instant.now());
    instruction.queue();
    instruction.startSending();
    instruction.fail();

    assertEquals(InvoiceStatus.ISSUED, invoice.status());
    assertEquals(DeliveryInstructionStatus.FAILED, instruction.status());
  }

  private static Invoice issuedInvoice() {
    Invoice invoice = Invoice.draft(1L, 10L, "INV-APP-1", new BigDecimal("100.00"));
    invoice.submit();
    invoice.approve();
    invoice.requestIssue();
    invoice.providerSuccess("PROVIDER-1");
    return invoice;
  }
}
