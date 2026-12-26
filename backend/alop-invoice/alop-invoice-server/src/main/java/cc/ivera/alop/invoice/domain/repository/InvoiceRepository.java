package cc.ivera.alop.invoice.domain.repository;

import cc.ivera.alop.invoice.domain.invoice.Invoice;
import java.util.Optional;

/** Tenant-scoped domain repository port for {@link Invoice}. */
public interface InvoiceRepository {
  Optional<Invoice> findById(long tenantId, long invoiceId);
  void save(Invoice invoice);
}
