package com.company.alop.payment.domain.policy;

import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.domain.model.Money;
import java.math.BigDecimal;

/**
 * Pure tenant-configurable policy determining whether a refund order requires workflow approval
 * before execution (DOMAIN-SPEC section 20).
 */
public final class RefundApprovalPolicy {

  private final Money autoApproveLimit;

  public RefundApprovalPolicy(Money autoApproveLimit) {
    if (autoApproveLimit == null) {
      throw new IllegalArgumentException("autoApproveLimit is required");
    }
    this.autoApproveLimit = autoApproveLimit;
  }

  public static RefundApprovalPolicy defaultCnyPolicy() {
    return new RefundApprovalPolicy(new Money(new BigDecimal("500.00"), "CNY"));
  }

  public boolean requiresApproval(PaymentScene scene, Money refundAmount) {
    if (scene == null || refundAmount == null) {
      throw new IllegalArgumentException("scene and refundAmount are required");
    }
    autoApproveLimit.requireCurrency(refundAmount);
    if (scene == PaymentScene.SECURITY_DEPOSIT || scene == PaymentScene.RESERVATION_DEPOSIT) {
      return true;
    }
    return refundAmount.amount().compareTo(autoApproveLimit.amount()) > 0;
  }
}
