package com.company.alop.payment.domain.refund;

import com.company.alop.payment.api.enums.RefundOrderStatus;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.model.PaymentDomainException;
import java.time.Instant;

public final class RefundOrder {
  private final long tenantId;
  private final long id;
  private final long paymentOrderId;
  private final Money amount;
  private final String reason;
  private RefundOrderStatus status;
  private String refundReservationId;
  private Instant unknownSince;

  private RefundOrder(long tenantId, long id, long paymentOrderId, Money amount, String reason) {
    if (tenantId <= 0 || id <= 0 || paymentOrderId <= 0 || amount == null || amount.isZero()
        || reason == null || reason.isBlank()) throw new IllegalArgumentException("refund fields are required");
    this.tenantId = tenantId;
    this.id = id;
    this.paymentOrderId = paymentOrderId;
    this.amount = amount;
    this.reason = reason.trim();
    this.status = RefundOrderStatus.DRAFT;
  }

  public static RefundOrder draft(long tenantId, long id, long paymentOrderId, Money amount, String reason) {
    return new RefundOrder(tenantId, id, paymentOrderId, amount, reason);
  }

  public static RefundOrder rehydrate(long tenantId, long id, long paymentOrderId, Money amount, String reason,
      RefundOrderStatus status, String refundReservationId, Instant unknownSince) {
    RefundOrder order = new RefundOrder(tenantId, id, paymentOrderId, amount, reason);
    order.status = status == null ? RefundOrderStatus.DRAFT : status;
    order.refundReservationId = refundReservationId;
    order.unknownSince = unknownSince;
    return order;
  }

  public void submit(String reservationId, boolean approvalRequired) {
    if (reservationId == null || reservationId.isBlank()) throw new PaymentDomainException("REFUND_RESERVATION_REQUIRED", "Finance reservation is required");
    if (status != RefundOrderStatus.DRAFT) throw invalid();
    refundReservationId = reservationId;
    status = approvalRequired ? RefundOrderStatus.PENDING_APPROVAL : RefundOrderStatus.APPROVED;
  }

  public void approve() { transition(RefundOrderStatus.PENDING_APPROVAL, RefundOrderStatus.APPROVED); }
  public void sendToProvider() { transition(RefundOrderStatus.APPROVED, RefundOrderStatus.PROCESSING); }
  public void providerSuccess() { transition(RefundOrderStatus.PROCESSING, RefundOrderStatus.SUCCESS); }
  public void providerFailed() { transitionAny(RefundOrderStatus.FAILED, RefundOrderStatus.PROCESSING, RefundOrderStatus.UNKNOWN); }
  public void providerUnknown(Instant since) {
    if (since == null) throw new IllegalArgumentException("unknownSince is required");
    transitionAny(RefundOrderStatus.UNKNOWN, RefundOrderStatus.PROCESSING, RefundOrderStatus.UNKNOWN);
    unknownSince = since;
  }
  public void querySuccess() { transitionAny(RefundOrderStatus.SUCCESS, RefundOrderStatus.UNKNOWN); }
  public void queryFailed() { transitionAny(RefundOrderStatus.FAILED, RefundOrderStatus.UNKNOWN); }
  public void queryUnknown(Instant since) { providerUnknown(since); }
  public void cancel() { transitionAny(RefundOrderStatus.CANCELLED, RefundOrderStatus.DRAFT, RefundOrderStatus.APPROVED); }

  private void transition(RefundOrderStatus expected, RefundOrderStatus target) {
    if (status != expected) throw invalid();
    status = target;
  }
  private void transitionAny(RefundOrderStatus target, RefundOrderStatus... allowed) {
    for (RefundOrderStatus allowedStatus : allowed) if (status == allowedStatus) { status = target; return; }
    throw invalid();
  }
  private PaymentDomainException invalid() { return new PaymentDomainException("REFUND_INVALID_STATE", "refund cannot transition from " + status); }

  public long tenantId() { return tenantId; }
  public long id() { return id; }
  public long paymentOrderId() { return paymentOrderId; }
  public Money amount() { return amount; }
  public String reason() { return reason; }
  public RefundOrderStatus status() { return status; }
  public String refundReservationId() { return refundReservationId; }
  public Instant unknownSince() { return unknownSince; }
}
