package com.company.alop.agreement.domain.sale;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure domain rules for first-hand developer presale (zero Spring/JDBC/MQ dependencies):
 * tiered 3% area settlement, milestone schedule builder with net-deducted CONVERTIBLE deposit,
 * 5-gate title-transfer precheck, and cancellation SoD validation.
 */
public final class SalePresaleDomain {

  public static final ErrorDefinition SALE_INVALID_STATE =
      new ErrorDefinition("SALE_INVALID_STATE", 409, false, "售卖单据当前状态不允许此操作");
  public static final ErrorDefinition SALE_SOD_VIOLATION =
      new ErrorDefinition("SALE_SOD_VIOLATION", 403, false, "退房申请人与审批人不能为同一人");
  public static final ErrorDefinition SALE_TRANSFER_BLOCKED =
      new ErrorDefinition("SALE_TRANSFER_BLOCKED", 409, false, "尚未满足产权过户全部前置门禁");
  public static final ErrorDefinition SALE_UNIT_ALREADY_RESERVED =
      new ErrorDefinition("SALE_UNIT_ALREADY_RESERVED", 409, false, "房源已被认购或售出");
  public static final ErrorDefinition SALE_UNKNOWN_BLOCKED =
      new ErrorDefinition("SALE_UNKNOWN_BLOCKED", 409, false, "当前处于 UNKNOWN 状态，须先查单核实，禁止盲目重试");

  private static final BigDecimal THREE_PCT = new BigDecimal("0.03");
  private static final BigDecimal DEFAULT_PENALTY_MULTIPLIER = new BigDecimal("2.0");

  private SalePresaleDomain() {
  }

  public record AreaSettlementResult(
      BigDecimal estimatedArea,
      BigDecimal measuredArea,
      BigDecimal diffArea,
      BigDecimal diffRatio,
      BigDecimal buyerPayableDiff,
      BigDecimal developerAbsorbedAmount,
      boolean buyerCanCancel) {}

  public record MilestoneSpec(
      int seq,
      String milestoneType,
      LocalDate dueDate,
      BigDecimal plannedAmount,
      boolean escrowRequired,
      long escrowAccountId) {}

  public static AreaSettlementResult calculateAreaSettlement(
      BigDecimal estimatedArea,
      BigDecimal measuredArea,
      BigDecimal unitPrice,
      String settlementRule,
      BigDecimal excessRefundMultiplier) {
    if (estimatedArea == null || estimatedArea.compareTo(BigDecimal.ZERO) <= 0
        || measuredArea == null || measuredArea.compareTo(BigDecimal.ZERO) <= 0
        || unitPrice == null || unitPrice.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("estimatedArea, measuredArea, and unitPrice must be positive");
    }
    BigDecimal diffArea = measuredArea.subtract(estimatedArea).setScale(2, RoundingMode.HALF_UP);
    BigDecimal diffRatio = diffArea.divide(estimatedArea, 6, RoundingMode.HALF_UP);
    String rule = (settlementRule == null || settlementRule.isBlank())
        ? "TIERED_3PCT" : settlementRule.trim().toUpperCase();
    BigDecimal multiplier = (excessRefundMultiplier == null || excessRefundMultiplier.compareTo(BigDecimal.ONE) < 0)
        ? DEFAULT_PENALTY_MULTIPLIER : excessRefundMultiplier;

    if ("EXACT_LINEAR".equals(rule)) {
      BigDecimal linear = diffArea.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
      return new AreaSettlementResult(
          estimatedArea.setScale(2, RoundingMode.HALF_UP),
          measuredArea.setScale(2, RoundingMode.HALF_UP),
          diffArea, diffRatio, linear, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), false);
    }

    BigDecimal absRatio = diffRatio.abs();
    BigDecimal capArea = estimatedArea.multiply(THREE_PCT);
    if (absRatio.compareTo(THREE_PCT) <= 0) {
      BigDecimal linear = diffArea.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
      return new AreaSettlementResult(
          estimatedArea.setScale(2, RoundingMode.HALF_UP),
          measuredArea.setScale(2, RoundingMode.HALF_UP),
          diffArea, diffRatio, linear, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), false);
    }
    if (diffArea.compareTo(BigDecimal.ZERO) > 0) {
      BigDecimal cappedPayable = capArea.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
      BigDecimal fullDiff = diffArea.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
      BigDecimal absorbed = fullDiff.subtract(cappedPayable).max(BigDecimal.ZERO);
      return new AreaSettlementResult(
          estimatedArea.setScale(2, RoundingMode.HALF_UP),
          measuredArea.setScale(2, RoundingMode.HALF_UP),
          diffArea, diffRatio, cappedPayable, absorbed, true);
    }
    BigDecimal absDiff = diffArea.abs();
    BigDecimal excessArea = absDiff.subtract(capArea).max(BigDecimal.ZERO);
    BigDecimal baseRefund = capArea.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
    BigDecimal excessRefund = excessArea.multiply(unitPrice).multiply(multiplier).setScale(2, RoundingMode.HALF_UP);
    BigDecimal totalRefundNeg = baseRefund.add(excessRefund).negate();
    BigDecimal extraPenalty = excessArea.multiply(unitPrice).multiply(multiplier.subtract(BigDecimal.ONE))
        .setScale(2, RoundingMode.HALF_UP);
    return new AreaSettlementResult(
        estimatedArea.setScale(2, RoundingMode.HALF_UP),
        measuredArea.setScale(2, RoundingMode.HALF_UP),
        diffArea, diffRatio, totalRefundNeg, extraPenalty, true);
  }

  public static List<MilestoneSpec> buildMilestones(
      String paymentMethod,
      BigDecimal totalAmount,
      BigDecimal depositAmount,
      String depositRule,
      BigDecimal downPaymentRatio,
      LocalDate firstDueDate,
      long escrowAccountId) {
    if (totalAmount == null || totalAmount.compareTo(BigDecimal.ZERO) <= 0 || firstDueDate == null) {
      throw new IllegalArgumentException("totalAmount (>0) and firstDueDate are required");
    }
    BigDecimal total = totalAmount.setScale(2, RoundingMode.HALF_UP);
    BigDecimal deposit = depositAmount == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        : depositAmount.setScale(2, RoundingMode.HALF_UP);
    if (deposit.compareTo(BigDecimal.ZERO) < 0 || deposit.compareTo(total) > 0) {
      throw new IllegalArgumentException("depositAmount must be between 0 and totalAmount");
    }
    boolean convertible = "CONVERTIBLE".equalsIgnoreCase(depositRule);
    String method = (paymentMethod == null || paymentMethod.isBlank())
        ? "MORTGAGE" : paymentMethod.trim().toUpperCase();

    List<MilestoneSpec> list = new ArrayList<>();
    int seq = 1;
    if (deposit.compareTo(BigDecimal.ZERO) > 0) {
      list.add(new MilestoneSpec(seq++, "SUBSCRIPTION_DEPOSIT", firstDueDate, deposit, true, escrowAccountId));
    }
    BigDecimal netCredit = convertible ? deposit : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    switch (method) {
      case "FULL_CASH" -> {
        BigDecimal balance = total.subtract(netCredit).max(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        list.add(new MilestoneSpec(seq, "BALANCE_PAYMENT", firstDueDate.plusDays(15), balance, true, escrowAccountId));
      }
      case "INSTALLMENT" -> {
        BigDecimal ratio = normalizeRatio(downPaymentRatio, new BigDecimal("0.30"));
        BigDecimal rawDown = total.multiply(ratio).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netDown = rawDown.subtract(netCredit).max(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        BigDecimal remainder = total.subtract(rawDown).max(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        BigDecimal firstHalf = remainder.divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
        BigDecimal secondHalf = remainder.subtract(firstHalf);
        list.add(new MilestoneSpec(seq++, "DOWN_PAYMENT", firstDueDate.plusDays(7), netDown, true, escrowAccountId));
        list.add(new MilestoneSpec(seq++, "INSTALLMENT", firstDueDate.plusDays(60), firstHalf, true, escrowAccountId));
        list.add(new MilestoneSpec(seq, "BALANCE_PAYMENT", firstDueDate.plusDays(120), secondHalf, true, escrowAccountId));
      }
      case "MORTGAGE" -> {
        BigDecimal ratio = normalizeRatio(downPaymentRatio, new BigDecimal("0.30"));
        BigDecimal rawDown = total.multiply(ratio).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netDown = rawDown.subtract(netCredit).max(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        BigDecimal loan = total.subtract(rawDown).max(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        list.add(new MilestoneSpec(seq++, "DOWN_PAYMENT", firstDueDate.plusDays(7), netDown, true, escrowAccountId));
        list.add(new MilestoneSpec(seq, "MORTGAGE_DISBURSEMENT", firstDueDate.plusDays(45), loan, true, escrowAccountId));
      }
      default -> throw new IllegalArgumentException("Unsupported paymentMethod: " + method);
    }
    return List.copyOf(list);
  }

  public static void validateTitleTransferGates(
      boolean allMilestonesSettled,
      boolean mortgageRequired,
      boolean mortgageDisbursed,
      boolean areaDiffSettled,
      boolean deedTaxCleared,
      boolean maintenanceFundCleared,
      String filingStatus) {
    if (!allMilestonesSettled
        || (mortgageRequired && !mortgageDisbursed)
        || !areaDiffSettled
        || !deedTaxCleared
        || !maintenanceFundCleared
        || !"FILED".equals(filingStatus)) {
      throw new BusinessException(SALE_TRANSFER_BLOCKED);
    }
  }

  public static void validateCancellationSod(long applicantId, long approverId) {
    if (applicantId <= 0 || approverId <= 0 || applicantId == approverId) {
      throw new BusinessException(SALE_SOD_VIOLATION);
    }
  }

  private static BigDecimal normalizeRatio(BigDecimal ratio, BigDecimal fallback) {
    BigDecimal r = ratio == null ? fallback : ratio;
    if (r.compareTo(BigDecimal.ZERO) <= 0 || r.compareTo(BigDecimal.ONE) >= 0) {
      throw new IllegalArgumentException("downPaymentRatio must be strictly between 0 and 1");
    }
    return r;
  }
}
