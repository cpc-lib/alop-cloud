package com.company.alop.crm.domain.repository;

import com.company.alop.crm.domain.quotation.Quotation;
import java.util.List;
import java.util.Optional;

public interface QuotationRepository {

  Optional<Quotation> findQuotation(long tenantId, long quotationId);

  List<Quotation> findQuotationsByCustomer(long tenantId, long customerId);

  List<Quotation> findQuotationsByOpportunity(long tenantId, long opportunityId);

  void save(Quotation quotation);
}
