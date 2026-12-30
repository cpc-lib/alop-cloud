package cc.ivera.alop.payment.domain.paymentorder;

import cc.ivera.alop.payment.api.enums.PaymentOrderStatus;
import cc.ivera.alop.payment.api.enums.PaymentScene;
import cc.ivera.alop.payment.api.enums.PaymentTransactionStatus;
import cc.ivera.alop.payment.api.enums.StatusSource;
import cc.ivera.alop.payment.domain.model.Money;
import cc.ivera.alop.payment.domain.model.PaymentDomainException;
import cc.ivera.alop.payment.domain.paymentattempt.PaymentAttempt;
import cc.ivera.alop.payment.domain.paymenttransaction.PaymentTransaction;
import java.time.Instant;

public final class PaymentOrder {
  private final long id;
  private final long tenantId;
  private final String paymentNo;
  private final long customerId;
  private final PaymentScene paymentScene;
  private final Money amount;
  private final Instant expireAt;
  private PaymentOrderStatus status;
  private PaymentAttempt activeAttempt;
  private PaymentTransaction paidTransaction;
  private Instant paidAt;
  private Money refundedAmount;
  private int version;

  private PaymentOrder(long id, long tenantId, String paymentNo, long customerId, PaymentScene paymentScene,
      Money amount, Instant expireAt) {
    if (id <= 0 || tenantId <= 0 || paymentNo == null || paymentNo.isBlank() || customerId <= 0
        || paymentScene == null || amount == null || amount.isZero() || expireAt == null) {
      throw new IllegalArgumentException("payment order fields are required");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.paymentNo = paymentNo.trim();
    this.customerId = customerId;
    this.paymentScene = paymentScene;
    this.amount = amount;
    this.expireAt = expireAt;
    this.status = PaymentOrderStatus.CREATED;
    this.refundedAmount = new Money(java.math.BigDecimal.ZERO, amount.currency());
  }

  public static PaymentOrder create(long tenantId, String paymentNo, long customerId,
      PaymentScene paymentScene, Money amount, Instant expireAt) {
    return new PaymentOrder(paymentNo.hashCode() & 0x7fffffffL, tenantId, paymentNo, customerId, paymentScene, amount, expireAt);
  }

  public static PaymentOrder create(long id, long tenantId, String paymentNo, long customerId,
      PaymentScene paymentScene, Money amount, Instant expireAt) {
    return new PaymentOrder(id, tenantId, paymentNo, customerId, paymentScene, amount, expireAt);
  }

  public static PaymentOrder rehydrate(long id, long tenantId, String paymentNo, long customerId,
      PaymentScene paymentScene, Money amount, Instant expireAt, PaymentOrderStatus status,
      Instant paidAt) {
    return rehydrate(id, tenantId, paymentNo, customerId, paymentScene, amount, expireAt, status, paidAt, 0);
  }

  public static PaymentOrder rehydrate(long id, long tenantId, String paymentNo, long customerId,
      PaymentScene paymentScene, Money amount, Instant expireAt, PaymentOrderStatus status,
      Instant paidAt, int version) {
    PaymentOrder order = new PaymentOrder(id, tenantId, paymentNo, customerId, paymentScene, amount, expireAt);
    order.status = status == null ? PaymentOrderStatus.CREATED : status;
    order.paidAt = paidAt;
    order.version = Math.max(0, version);
    return order;
  }

  public int version() {
    return version;
  }

  public void startAttempt(PaymentAttempt attempt) {
    if (attempt == null || attempt.tenantId() != tenantId || !attempt.paymentOrderNo().equals(paymentNo)) {
      throw new PaymentDomainException("PAYMENT_TENANT_OR_ORDER_MISMATCH", "attempt does not belong to order");
    }
    if (status != PaymentOrderStatus.CREATED && status != PaymentOrderStatus.PAYING) {
      throw new PaymentDomainException("PAYMENT_ORDER_INVALID_STATE", "order cannot create an attempt in " + status);
    }
    if (activeAttempt != null && activeAttempt.status().active()) {
      throw new PaymentDomainException("PAYMENT_UNKNOWN_ATTEMPT_BLOCKS_RETRY",
          "an active attempt must be resolved before creating another attempt");
    }
    if (attempt.status() != cc.ivera.alop.payment.api.enums.PaymentAttemptStatus.INITIATED) {
      throw new PaymentDomainException("PAYMENT_ATTEMPT_INVALID_STATE", "new attempt must be INITIATED");
    }
    activeAttempt = attempt;
    status = PaymentOrderStatus.PAYING;
  }

  public void succeed(PaymentTransaction transaction, boolean lateSuccess) {
    requireVerifiedTransaction(transaction);
    if (status == PaymentOrderStatus.CLOSED && !lateSuccess) {
      throw new PaymentDomainException("PAYMENT_LATE_SUCCESS_REQUIRES_EXPLICIT_PATH", "closed order needs late-success command");
    }
    if (status != PaymentOrderStatus.PAYING && !(status == PaymentOrderStatus.CLOSED && lateSuccess)) {
      throw new PaymentDomainException("PAYMENT_ORDER_INVALID_STATE", "order cannot succeed in " + status);
    }
    if (activeAttempt == null || activeAttempt.id() != transaction.attemptId()) {
      throw new PaymentDomainException("PAYMENT_ATTEMPT_MISMATCH", "transaction is not for active attempt");
    }
    if (activeAttempt.status() != cc.ivera.alop.payment.api.enums.PaymentAttemptStatus.SUCCESS) {
      activeAttempt.callbackSuccess(transaction);
    }
    paidTransaction = transaction;
    paidAt = transaction.occurredAt();
    status = PaymentOrderStatus.SUCCESS;
  }

  public void recordLateSuccess(PaymentTransaction transaction) { succeed(transaction, true); }

  public void close(String reasonCode) {
    if (status != PaymentOrderStatus.CREATED && status != PaymentOrderStatus.PAYING) {
      throw new PaymentDomainException("PAYMENT_ORDER_INVALID_STATE", "order cannot close in " + status);
    }
    if (activeAttempt != null && activeAttempt.status() == cc.ivera.alop.payment.api.enums.PaymentAttemptStatus.UNKNOWN) {
      throw new PaymentDomainException("PAYMENT_UNKNOWN_ATTEMPT_BLOCKS_CLOSE", "unknown attempt must be queried first");
    }
    status = PaymentOrderStatus.CLOSED;
  }

  public void applyRefundSuccess(Money totalRefunded) {
    if (status != PaymentOrderStatus.SUCCESS && status != PaymentOrderStatus.PARTIALLY_REFUNDED) {
      throw new PaymentDomainException("PAYMENT_ORDER_INVALID_STATE", "order is not refundable");
    }
    amount.requireCurrency(totalRefunded);
    if (totalRefunded.amount().compareTo(amount.amount()) > 0) {
      throw new PaymentDomainException("REFUND_AMOUNT_EXCEEDED", "refund exceeds paid amount");
    }
    refundedAmount = totalRefunded;
    status = totalRefunded.amount().compareTo(amount.amount()) == 0
        ? PaymentOrderStatus.REFUNDED : PaymentOrderStatus.PARTIALLY_REFUNDED;
  }

  private void requireVerifiedTransaction(PaymentTransaction transaction) {
    if (transaction == null || transaction.status() != PaymentTransactionStatus.SUCCESS) {
      throw new PaymentDomainException("PAYMENT_TRANSACTION_NOT_VERIFIED", "verified transaction is required");
    }
    transaction.requireOrder(tenantId, id());
    amount.requireExact(transaction.amount());
  }

  public long id() { return id; }

  public static PaymentTransaction confirmedTransaction(PaymentOrder order, PaymentAttempt attempt,
      String channelTradeNo, Instant occurredAt) {
    if (order == null || attempt == null) throw new IllegalArgumentException("order and attempt are required");
    return new PaymentTransaction(
        attempt.id() + 1, order.tenantId, order.id(), attempt.id(), attempt.channel(),
        "merchant", null, channelTradeNo, order.amount, PaymentTransactionStatus.SUCCESS,
        occurredAt, StatusSource.CALLBACK);
  }

  public long tenantId() { return tenantId; }
  public String paymentNo() { return paymentNo; }
  public long customerId() { return customerId; }
  public PaymentScene paymentScene() { return paymentScene; }
  public Money amount() { return amount; }
  public Instant expireAt() { return expireAt; }
  public PaymentOrderStatus status() { return status; }
  public PaymentAttempt activeAttempt() { return activeAttempt; }
  public PaymentTransaction paidTransaction() { return paidTransaction; }
  public Instant paidAt() { return paidAt; }
  public Money refundedAmount() { return refundedAmount; }
}
