package com.company.alop.invoice.api.client;

import com.company.alop.invoice.api.dto.DeliveryInstructionDto;
import com.company.alop.invoice.api.dto.InvoiceSummaryDto;
import java.util.Optional;

/** Internal query contract exposed by alop-invoice to sibling services. */
public interface InvoiceQueryClient {

  Optional<String> findInvoiceStatus(long tenantId, long invoiceId);

  Optional<InvoiceSummaryDto> findInvoiceSummary(long tenantId, long invoiceId);

  Optional<DeliveryInstructionDto> getDeliveryInstruction(long tenantId, long instructionId);
}
