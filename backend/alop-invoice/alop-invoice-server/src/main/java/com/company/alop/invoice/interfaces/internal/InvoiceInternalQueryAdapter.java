package com.company.alop.invoice.interfaces.internal;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.invoice.api.client.InvoiceQueryClient;
import com.company.alop.invoice.api.dto.DeliveryInstructionDto;
import com.company.alop.invoice.api.dto.InvoiceSummaryDto;
import com.company.alop.invoice.application.assembler.InvoiceDtoAssembler;
import com.company.alop.invoice.application.service.InvoiceService;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;

/** In-process internal query adapter enforcing tenant isolation before delegating to {@link InvoiceService}. */
public final class InvoiceInternalQueryAdapter implements InvoiceQueryClient {

  private final InvoiceService invoiceService;

  public InvoiceInternalQueryAdapter(InvoiceService invoiceService) {
    this.invoiceService = Objects.requireNonNull(invoiceService, "invoiceService");
  }

  @Override
  public Optional<String> findInvoiceStatus(long tenantId, long invoiceId) {
    requirePositiveTenant(tenantId);
    try {
      return Optional.ofNullable(invoiceService.findInvoiceStatus(tenantId, invoiceId));
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to query invoice status", ex);
    }
  }

  @Override
  public Optional<InvoiceSummaryDto> findInvoiceSummary(long tenantId, long invoiceId) {
    requirePositiveTenant(tenantId);
    return Optional.empty();
  }

  @Override
  public Optional<DeliveryInstructionDto> getDeliveryInstruction(long tenantId, long instructionId) {
    requirePositiveTenant(tenantId);
    try {
      return Optional.of(InvoiceDtoAssembler.toDto(invoiceService.getDeliveryInstruction(tenantId, instructionId)));
    } catch (BusinessException ex) {
      if (InvoiceService.INVOICE_NOT_FOUND.code().equals(ex.error().code())) {
        return Optional.empty();
      }
      throw ex;
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to query delivery instruction", ex);
    }
  }

  private static void requirePositiveTenant(long tenantId) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
  }
}
