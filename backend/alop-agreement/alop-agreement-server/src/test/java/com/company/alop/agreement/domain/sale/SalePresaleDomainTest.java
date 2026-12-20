package com.company.alop.agreement.domain.sale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SalePresaleDomainTest {

  @Test
  void computesTieredThreePercentAreaSettlementAndDeveloperAbsorptionOrDoubleRefund() {
    BigDecimal unitPrice = new BigDecimal("10000.00");

    // +2%: linear supplement, buyer cannot cancel
    var within = SalePresaleDomain.calculateAreaSettlement(
        new BigDecimal("100.00"), new BigDecimal("102.00"), unitPrice, "TIERED_3PCT", new BigDecimal("2.0"));
    assertEquals(new BigDecimal("20000.00"), within.buyerPayableDiff());
    assertEquals(new BigDecimal("0.00"), within.developerAbsorbedAmount());
    assertFalse(within.buyerCanCancel());

    // +4.5%: buyer pays capped 3% (30,000), developer absorbs 1.5% (15,000), buyer can cancel
    var over = SalePresaleDomain.calculateAreaSettlement(
        new BigDecimal("100.00"), new BigDecimal("104.50"), unitPrice, "TIERED_3PCT", new BigDecimal("2.0"));
    assertEquals(new BigDecimal("30000.00"), over.buyerPayableDiff());
    assertEquals(new BigDecimal("15000.00"), over.developerAbsorbedAmount());
    assertTrue(over.buyerCanCancel());

    // -5.0%: within 3% single refund (30,000) + beyond 3% double refund (2 * 20,000 = 40,000) => -70,000
    var under = SalePresaleDomain.calculateAreaSettlement(
        new BigDecimal("100.00"), new BigDecimal("95.00"), unitPrice, "TIERED_3PCT", new BigDecimal("2.0"));
    assertEquals(new BigDecimal("-70000.00"), under.buyerPayableDiff());
    assertEquals(new BigDecimal("20000.00"), under.developerAbsorbedAmount());
    assertTrue(under.buyerCanCancel());
  }

  @Test
  void buildsMortgageMilestonesWithNetDeductedConvertibleDepositAndEnforcesTransferGatesAndSod() {
    List<SalePresaleDomain.MilestoneSpec> ms = SalePresaleDomain.buildMilestones(
        "MORTGAGE", new BigDecimal("2000000.00"), new BigDecimal("100000.00"),
        "CONVERTIBLE", new BigDecimal("0.30"), LocalDate.of(2026, 12, 19), 88L);
    assertEquals(3, ms.size());
    assertEquals(new BigDecimal("100000.00"), ms.get(0).plannedAmount());
    // Raw 30% down payment = 600,000 minus 100,000 convertible deposit = 500,000 net
    assertEquals(new BigDecimal("500000.00"), ms.get(1).plannedAmount());
    assertEquals(new BigDecimal("1400000.00"), ms.get(2).plannedAmount());
    assertTrue(ms.stream().allMatch(SalePresaleDomain.MilestoneSpec::escrowRequired));

    // Title transfer gates block when filing is not FILED or mortgage not disbursed
    assertThrows(BusinessException.class, () ->
        SalePresaleDomain.validateTitleTransferGates(true, true, true, true, true, true, "UNKNOWN"));
    assertThrows(BusinessException.class, () ->
        SalePresaleDomain.validateTitleTransferGates(true, true, false, true, true, true, "FILED"));
    SalePresaleDomain.validateTitleTransferGates(true, true, true, true, true, true, "FILED");

    // Cancellation SoD blocks self-approval
    assertThrows(BusinessException.class, () -> SalePresaleDomain.validateCancellationSod(10L, 10L));
    SalePresaleDomain.validateCancellationSod(10L, 20L);
  }
}
