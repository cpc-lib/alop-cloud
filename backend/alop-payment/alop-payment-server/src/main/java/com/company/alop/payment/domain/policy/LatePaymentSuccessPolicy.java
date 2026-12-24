package com.company.alop.payment.domain.policy;

import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.api.enums.PaymentTransactionStatus;
import com.company.alop.payment.domain.model.PaymentDomainException;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;

/**
 * Governs late provider success on CLOSED payment orders (DOMAIN-SPEC section 16).
 *
 * <p>A real provider fund fact must never be discarded. Ordinary admin APIs cannot move
 * {@code CLOSED -> SUCCESS}; only a verified provider transaction may trigger
 * {@code LATE_PROVIDER_SUCCESS} with HIGH audit severity.
 */
public final class LatePaymentSuccessPolicy {

  public static final String REASON_CODE = "LATE_PROVIDER_SUCCESS";
  public static final String AUDIT_SEVERITY = "HIGH";

  public record Decision(boolean accepted, String reasonCode, String auditSeverity) {}

  public Decision evaluate(PaymentOrder order, PaymentTransaction transaction) {
    if (order == null || transaction == null) {
      throw new IllegalArgumentException("order and transaction are required");
    }
    if (transaction.status() != PaymentTransactionStatus.SUCCESS) {
      throw new PaymentDomainException(
          "PAYMENT_TRANSACTION_NOT_VERIFIED",
          "late success requires a verified SUCCESS provider transaction");
    }
    transaction.requireOrder(order.tenantId(), order.id());
    order.amount().requireExact(transaction.amount());
    if (order.status() != PaymentOrderStatus.CLOSED) {
      return new Decision(false, "NOT_CLOSED_ORDER", "INFO");
    }
    return new Decision(true, REASON_CODE, AUDIT_SEVERITY);
  }
}
