package com.company.alop.invoice.domain.repository;

import com.company.alop.invoice.domain.relation.InvoiceRelation;
import java.util.List;

/** Tenant-scoped domain repository port for {@link InvoiceRelation}. */
public interface InvoiceRelationRepository {
  List<InvoiceRelation> findBySourceInvoiceId(long tenantId, long sourceInvoiceId);
  void save(InvoiceRelation relation);
}
