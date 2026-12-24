package com.company.alop.billing.domain.policy;

import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Executes the frozen V7.0 billing calculation pipeline in strict order:
 * Base -> Proration -> Escalation -> Discount -> Waiver -> Tax -> Rounding.
 */
public final class ChargeCalculationPipeline {

  public record Input(
      BigDecimal baseAmount,
      BigDecimal prorationFactor,
      BigDecimal escalationRate,
      BigDecimal discountAmount,
      BigDecimal waiverAmount,
      BigDecimal taxRate,
      int scale) {
    public Input {
      if (baseAmount == null || baseAmount.signum() < 0) {
        throw new BillingDomainException("CALC_BASE_INVALID", "Base amount must be non-negative");
      }
      if (prorationFactor != null && prorationFactor.signum() < 0) {
        throw new BillingDomainException("CALC_PRORATION_INVALID", "Proration factor must be non-negative");
      }
      if (escalationRate != null && escalationRate.compareTo(BigDecimal.ONE.negate()) < 0) {
        throw new BillingDomainException("CALC_ESCALATION_INVALID", "Escalation rate is invalid");
      }
      if (discountAmount != null && discountAmount.signum() < 0) {
        throw new BillingDomainException("CALC_DISCOUNT_INVALID", "Discount amount must be non-negative");
      }
      if (waiverAmount != null && waiverAmount.signum() < 0) {
        throw new BillingDomainException("CALC_WAIVER_INVALID", "Waiver amount must be non-negative");
      }
      if (taxRate != null && taxRate.signum() < 0) {
        throw new BillingDomainException("CALC_TAX_INVALID", "Tax rate must be non-negative");
      }
      if (scale < 0 || scale > 6) {
        throw new BillingDomainException("CALC_SCALE_INVALID", "Rounding scale must be between 0 and 6");
      }
    }
  }

  public record Result(
      BigDecimal baseAmount,
      BigDecimal preAdjustmentAmount,
      BigDecimal adjustmentAmount,
      BigDecimal taxAmount,
      BigDecimal finalAmount,
      CalculationTrace trace) {}

  private ChargeCalculationPipeline() {}

  public static Result execute(String policyName, Input input) {
    if (input == null) {
      throw new BillingDomainException("CALC_INPUT_REQUIRED", "Calculation input is required");
    }
    CalculationTrace.Builder trace = CalculationTrace.builder(policyName);
    BigDecimal current = input.baseAmount();
    trace.step(ChargeCalculationOrder.BASE, input.baseAmount(), current, "base");

    BigDecimal proration = input.prorationFactor() == null ? BigDecimal.ONE : input.prorationFactor();
    BigDecimal afterProration = current.multiply(proration);
    trace.step(ChargeCalculationOrder.PRORATION, current, afterProration, "factor=" + proration.toPlainString());
    current = afterProration;

    BigDecimal escalation = input.escalationRate() == null ? BigDecimal.ZERO : input.escalationRate();
    BigDecimal afterEscalation = current.multiply(BigDecimal.ONE.add(escalation));
    trace.step(ChargeCalculationOrder.ESCALATION, current, afterEscalation, "rate=" + escalation.toPlainString());
    current = afterEscalation;
    BigDecimal preAdjustment = current;

    BigDecimal discount = input.discountAmount() == null ? BigDecimal.ZERO : input.discountAmount();
    if (discount.compareTo(current) > 0) {
      throw new BillingDomainException("CALC_DISCOUNT_EXCEEDS_AMOUNT", "Discount exceeds calculated amount");
    }
    BigDecimal afterDiscount = current.subtract(discount);
    trace.step(ChargeCalculationOrder.DISCOUNT, current, afterDiscount, "discount=" + discount.toPlainString());
    current = afterDiscount;

    BigDecimal waiver = input.waiverAmount() == null ? BigDecimal.ZERO : input.waiverAmount();
    if (waiver.compareTo(current) > 0) {
      throw new BillingDomainException("CALC_WAIVER_EXCEEDS_AMOUNT", "Waiver exceeds remaining amount");
    }
    BigDecimal afterWaiver = current.subtract(waiver);
    trace.step(ChargeCalculationOrder.WAIVER, current, afterWaiver, "waiver=" + waiver.toPlainString());
    current = afterWaiver;

    BigDecimal taxRate = input.taxRate() == null ? BigDecimal.ZERO : input.taxRate();
    BigDecimal taxAmount = current.multiply(taxRate);
    BigDecimal afterTax = current.add(taxAmount);
    trace.step(ChargeCalculationOrder.TAX, current, afterTax, "taxRate=" + taxRate.toPlainString());
    current = afterTax;

    BigDecimal rounded = current.setScale(input.scale(), RoundingMode.HALF_UP);
    trace.step(ChargeCalculationOrder.ROUNDING, current, rounded, "HALF_UP scale=" + input.scale());

    return new Result(
        input.baseAmount().setScale(input.scale(), RoundingMode.HALF_UP),
        preAdjustment.setScale(input.scale(), RoundingMode.HALF_UP),
        discount.add(waiver).setScale(input.scale(), RoundingMode.HALF_UP),
        taxAmount.setScale(input.scale(), RoundingMode.HALF_UP),
        rounded,
        trace.build());
  }
}
