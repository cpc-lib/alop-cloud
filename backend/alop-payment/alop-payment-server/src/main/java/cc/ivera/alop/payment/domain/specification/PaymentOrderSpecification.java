package cc.ivera.alop.payment.domain.specification;

import cc.ivera.alop.payment.domain.model.PaymentDomainException;
import cc.ivera.alop.payment.domain.paymentattempt.PaymentAttempt;
import cc.ivera.alop.payment.domain.paymentorder.PaymentOrder;

public final class PaymentOrderSpecification {
  private PaymentOrderSpecification() {}

  public static void requireAttemptCanBeCreated(PaymentOrder order, PaymentAttempt currentAttempt) {
    if (order == null) throw new IllegalArgumentException("order is required");
    if (currentAttempt != null && currentAttempt.status().active()) {
      throw new PaymentDomainException("PAYMENT_UNKNOWN_ATTEMPT_BLOCKS_RETRY",
          "active attempt must be resolved before retrying");
    }
  }
}
