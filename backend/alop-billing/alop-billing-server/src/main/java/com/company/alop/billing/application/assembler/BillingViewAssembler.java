package com.company.alop.billing.application.assembler;

import com.company.alop.billing.api.dto.BillItemView;
import com.company.alop.billing.api.dto.BillView;
import com.company.alop.billing.api.dto.BillingPlanView;
import com.company.alop.billing.domain.bill.Bill;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.domain.billingplan.BillingPlan;
import java.math.BigDecimal;
import java.util.List;

/**
 * Pure assembler translating Billing domain aggregates into API view DTOs.
 */
public final class BillingViewAssembler {

  private BillingViewAssembler() {}

  public static BillView toBillView(Bill bill) {
    List<BillItemView> items = bill.items().stream()
        .map(item -> toBillItemView(bill.id(), item, null, null, null, null))
        .toList();
    return new BillView(
        bill.id(),
        bill.tenantId(),
        bill.billNo(),
        bill.agreementId(),
        bill.customerId(),
        bill.originalAmount(),
        bill.adjustmentAmount(),
        bill.payableAmount(),
        bill.dueDate(),
        bill.status(),
        bill.version(),
        items);
  }

  public static BillItemView toBillItemView(
      long billId,
      BillItem item,
      Long sourceMeterReadingId,
      Long sourceTariffPlanId,
      BigDecimal usageQuantity,
      String usageUnit) {
    return new BillItemView(
        item.id(),
        billId,
        item.chargeType(),
        item.quantity(),
        item.unitPrice(),
        item.originalAmount(),
        item.discountAmount(),
        item.finalAmount(),
        item.sourceRuleId(),
        item.calculationTrace(),
        sourceMeterReadingId,
        sourceTariffPlanId,
        usageQuantity,
        usageUnit);
  }

  public static BillingPlanView toBillingPlanView(BillingPlan plan, int itemCount) {
    return new BillingPlanView(
        plan.id(),
        plan.tenantId(),
        plan.agreementId(),
        plan.planVersion(),
        plan.status(),
        itemCount);
  }
}
