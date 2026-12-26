package cc.ivera.alop.crm.domain.service;

import cc.ivera.alop.crm.api.enums.CustomerStatus;
import cc.ivera.alop.crm.domain.customer.Customer;
import cc.ivera.alop.crm.domain.policy.CustomerBlacklistPolicy;
import cc.ivera.alop.crm.domain.policy.QuotationPricingPolicy;
import cc.ivera.alop.crm.domain.quotation.Quotation;
import cc.ivera.alop.crm.domain.quotation.QuotationItem;
import cc.ivera.alop.crm.domain.quotation.QuotationVersion;
import java.time.Instant;
import java.util.List;

/** Pure domain service coordinating CRM aggregates and policies. */
public class CrmDomainService {

  public Quotation createQuotation(
      long id, long tenantId, String quotationNo, long customerId, long opportunityId,
      long versionId, String currency, Instant validFrom, Instant validUntil,
      java.math.BigDecimal depositAmount, Integer billingCycleMonths, long createdBy,
      List<QuotationItem> items, boolean specialApproval, Instant now) {
    QuotationPricingPolicy.validate(items, specialApproval);
    QuotationVersion version = QuotationVersion.create(
        versionId, tenantId, id, 1, currency, validFrom, validUntil, depositAmount,
        billingCycleMonths, createdBy, items, now);
    return Quotation.create(id, tenantId, quotationNo, customerId, opportunityId, version);
  }

  public QuotationVersion addQuotationVersion(
      Quotation quotation, long versionId, String currency, Instant validFrom, Instant validUntil,
      java.math.BigDecimal depositAmount, Integer billingCycleMonths, long createdBy,
      List<QuotationItem> items, boolean specialApproval, Instant now) {
    QuotationPricingPolicy.validate(items, specialApproval);
    QuotationVersion version = QuotationVersion.create(
        versionId, quotation.tenantId, quotation.id, quotation.currentVersionNo + 1,
        currency, validFrom, validUntil, depositAmount, billingCycleMonths, createdBy, items, now);
    return quotation.addVersion(version);
  }

  public void assertCustomerBookable(Customer customer, boolean overrideApproved) {
    CustomerBlacklistPolicy.assertNotBlacklisted(customer, overrideApproved);
  }

  public boolean isCustomerActive(Customer customer) {
    return customer != null && customer.status == CustomerStatus.ACTIVE;
  }
}
