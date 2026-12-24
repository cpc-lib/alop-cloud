package com.company.alop.invoice.domain.repository;

import com.company.alop.invoice.domain.delivery.DeliveryInstruction;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped domain repository port for {@link DeliveryInstruction}. */
public interface DeliveryInstructionRepository {
  Optional<DeliveryInstruction> findById(long tenantId, long instructionId);
  List<DeliveryInstruction> findByInvoiceId(long tenantId, long invoiceId);
  void save(DeliveryInstruction instruction);
}
