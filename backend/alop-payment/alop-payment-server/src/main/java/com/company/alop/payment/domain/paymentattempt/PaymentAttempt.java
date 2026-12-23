package com.company.alop.payment.domain.paymentattempt;

import com.company.alop.payment.api.enums.PaymentAttemptStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import com.company.alop.payment.domain.model.PaymentDomainException;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import java.time.Instant;

public final class PaymentAttempt {
  private final long id;
  private final long tenantId;
  private final String paymentOrderNo;
  private final PaymentChannel channel;
  private final PaymentMethod paymentMethod;
  private final long merchantConfigId;
  private final String credentialRef;
  private final String providerRequestNo;
  private final Instant expireAt;
  private PaymentAttemptStatus status;
  private Instant unknownSince;

  private PaymentAttempt(long id, long tenantId, String paymentOrderNo, PaymentChannel channel,
      PaymentMethod paymentMethod, long merchantConfigId, String credentialRef,
      String providerRequestNo, Instant expireAt) {
    if (id <= 0 || tenantId <= 0 || paymentOrderNo == null || paymentOrderNo.isBlank()
        || channel == null || paymentMethod == null || merchantConfigId <= 0
        || credentialRef == null || credentialRef.isBlank() || providerRequestNo == null
        || providerRequestNo.isBlank() || expireAt == null) {
      throw new IllegalArgumentException("payment attempt fields are required");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.paymentOrderNo = paymentOrderNo;
    this.channel = channel;
    this.paymentMethod = paymentMethod;
    this.merchantConfigId = merchantConfigId;
    this.credentialRef = credentialRef;
    this.providerRequestNo = providerRequestNo;
    this.expireAt = expireAt;
    this.status = PaymentAttemptStatus.INITIATED;
  }

  public static PaymentAttempt initiated(long id, long tenantId, String paymentOrderNo,
      PaymentChannel channel, PaymentMethod paymentMethod, long merchantConfigId,
      String credentialRef, String providerRequestNo, Instant expireAt) {
    return new PaymentAttempt(id, tenantId, paymentOrderNo, channel, paymentMethod,
        merchantConfigId, credentialRef, providerRequestNo, expireAt);
  }

  public void providerPrepayCreated() { transition(PaymentAttemptStatus.INITIATED, PaymentAttemptStatus.PREPAY_CREATED); }
  public void clientLaunched() { transition(PaymentAttemptStatus.PREPAY_CREATED, PaymentAttemptStatus.USER_PAYING); }
  public void providerFailed() { transitionAny(PaymentAttemptStatus.FAILED, PaymentAttemptStatus.INITIATED, PaymentAttemptStatus.PREPAY_CREATED, PaymentAttemptStatus.USER_PAYING, PaymentAttemptStatus.UNKNOWN); }
  public void providerUnknown(Instant since) {
    if (since == null) throw new IllegalArgumentException("unknownSince is required");
    transitionAny(PaymentAttemptStatus.UNKNOWN, PaymentAttemptStatus.INITIATED, PaymentAttemptStatus.PREPAY_CREATED, PaymentAttemptStatus.USER_PAYING, PaymentAttemptStatus.UNKNOWN);
    unknownSince = since;
  }
  public void callbackSuccess(PaymentTransaction transaction) { success(transaction); }
  public void querySuccess(PaymentTransaction transaction) { success(transaction); }
  public void queryFailed() { transitionAny(PaymentAttemptStatus.FAILED, PaymentAttemptStatus.USER_PAYING, PaymentAttemptStatus.UNKNOWN); }
  public void queryClosed() { transitionAny(PaymentAttemptStatus.CLOSED, PaymentAttemptStatus.USER_PAYING, PaymentAttemptStatus.UNKNOWN); }
  public void close() { transitionAny(PaymentAttemptStatus.CLOSED, PaymentAttemptStatus.INITIATED, PaymentAttemptStatus.PREPAY_CREATED, PaymentAttemptStatus.USER_PAYING); }
  public void expire() { transitionAny(PaymentAttemptStatus.EXPIRED, PaymentAttemptStatus.PREPAY_CREATED, PaymentAttemptStatus.USER_PAYING); }

  private void success(PaymentTransaction transaction) {
    if (transaction == null) throw new IllegalArgumentException("transaction is required");
    if (transaction.tenantId() != tenantId || transaction.channel() != channel) {
      throw new PaymentDomainException("PAYMENT_ATTEMPT_MISMATCH", "transaction does not belong to attempt");
    }
    transitionAny(PaymentAttemptStatus.SUCCESS, PaymentAttemptStatus.USER_PAYING, PaymentAttemptStatus.UNKNOWN);
  }

  private void transition(PaymentAttemptStatus expected, PaymentAttemptStatus target) {
    if (status != expected) throw invalidTransition(target);
    status = target;
  }

  private void transitionAny(PaymentAttemptStatus target, PaymentAttemptStatus... allowed) {
    for (PaymentAttemptStatus candidate : allowed) if (status == candidate) { status = target; return; }
    throw invalidTransition(target);
  }

  private PaymentDomainException invalidTransition(PaymentAttemptStatus target) {
    return new PaymentDomainException("PAYMENT_ATTEMPT_INVALID_STATE", status + " cannot transition to " + target);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String paymentOrderNo() { return paymentOrderNo; }
  public PaymentChannel channel() { return channel; }
  public PaymentMethod paymentMethod() { return paymentMethod; }
  public long merchantConfigId() { return merchantConfigId; }
  public String credentialRef() { return credentialRef; }
  public String providerRequestNo() { return providerRequestNo; }
  public Instant expireAt() { return expireAt; }
  public PaymentAttemptStatus status() { return status; }
  public Instant unknownSince() { return unknownSince; }
}
