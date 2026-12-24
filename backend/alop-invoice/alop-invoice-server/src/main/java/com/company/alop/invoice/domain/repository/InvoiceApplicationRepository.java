package com.company.alop.invoice.domain.repository;

import com.company.alop.invoice.domain.application.InvoiceApplicationRecord;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped domain repository port for {@link InvoiceApplicationRecord}. */
public interface InvoiceApplicationRepository {
  Optional<InvoiceApplicationRecord> findById(long tenantId, long applicationId);
  Optional<InvoiceApplicationRecord> findByApplicationNo(long tenantId, String applicationNo);
  List<InvoiceApplicationRecord> listUnknown(int limit);
  void save(InvoiceApplicationRecord application);
}
