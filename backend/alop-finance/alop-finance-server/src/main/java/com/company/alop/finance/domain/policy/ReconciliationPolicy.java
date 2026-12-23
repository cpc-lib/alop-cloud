package com.company.alop.finance.domain.policy;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class ReconciliationPolicy {

  public static final BigDecimal TOLERANCE = new BigDecimal("0.01");

  private ReconciliationPolicy() {}

  /** Any absolute difference of at least 0.01 RMB is a reconciliation mismatch. */
  public static boolean isMismatch(BigDecimal channelAmount, BigDecimal localAmount) {
    if (channelAmount == null || localAmount == null) {
      return true;
    }
    BigDecimal diff = channelAmount.subtract(localAmount).abs().setScale(2, RoundingMode.HALF_UP);
    return diff.compareTo(TOLERANCE) >= 0;
  }

  public static String classify(BigDecimal channelAmount, BigDecimal localAmount) {
    if (channelAmount == null && localAmount == null) {
      return "BOTH_MISSING";
    }
    if (channelAmount != null && localAmount == null) {
      return "CHANNEL_ONLY";
    }
    if (channelAmount == null) {
      return "LOCAL_ONLY";
    }
    return isMismatch(channelAmount, localAmount) ? "AMOUNT_MISMATCH" : "MATCHED";
  }
}
