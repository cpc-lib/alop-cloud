package com.company.alop.ap.domain.payout;

import com.company.alop.ap.api.enums.PayoutStatus;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import java.time.Instant;
import java.util.Objects;

/** External payout execution aggregate; UNKNOWN is never retried blindly. */
public final class PayoutOrder {
  private final String payoutNo;
  private final long requestId;
  private final String channel;
  private final String providerRequestNo;
  private final Money amount;
  private PayoutStatus status;
  private String providerStatus;
  private Instant unknownSince;
  private Instant lastQueryAt;
  private int queryCount;
  private int version;
  private boolean reservationHeld;
  private boolean lateSuccess;

  private PayoutOrder(
      String payoutNo,
      long requestId,
      String channel,
      String providerRequestNo,
      Money amount) {
    if (payoutNo == null || payoutNo.isBlank() || requestId <= 0
        || channel == null || channel.isBlank()
        || providerRequestNo == null || providerRequestNo.isBlank()
        || amount == null || !amount.isPositive()) {
      throw new IllegalArgumentException("payout identity, channel and amount are required");
    }
    this.payoutNo = payoutNo.trim();
    this.requestId = requestId;
    this.channel = channel.trim();
    this.providerRequestNo = providerRequestNo.trim();
    this.amount = amount;
    this.status = PayoutStatus.INITIATED;
    this.providerStatus = "INITIATED";
    this.reservationHeld = true;
  }

  public static PayoutOrder initiated(
      String payoutNo,
      long requestId,
      String channel,
      String providerRequestNo,
      Money amount) {
    return new PayoutOrder(payoutNo, requestId, channel, providerRequestNo, amount);
  }

  public static PayoutOrder restore(
      String payoutNo,
      long requestId,
      String channel,
      String providerRequestNo,
      Money amount,
      PayoutStatus status,
      String providerStatus,
      Instant unknownSince,
      Instant lastQueryAt,
      int queryCount,
      int version,
      boolean reservationHeld,
      boolean lateSuccess) {
    PayoutOrder order = new PayoutOrder(payoutNo, requestId, channel, providerRequestNo, amount);
    Objects.requireNonNull(status, "status must not be null");
    if (queryCount < 0 || version < 0) {
      throw new IllegalArgumentException("queryCount and version must not be negative");
    }
    order.status = status;
    order.providerStatus = providerStatus;
    order.unknownSince = unknownSince;
    order.lastQueryAt = lastQueryAt;
    order.queryCount = queryCount;
    order.version = version;
    order.reservationHeld = reservationHeld;
    order.lateSuccess = lateSuccess;
    return order;
  }

  public void startProcessing() {
    status = PayoutStateMachine.transition(status, PayoutStateMachine.Trigger.START_PROCESSING);
    providerStatus = "PROCESSING";
    version++;
  }

  public void markSuccess(Instant succeededAt) {
    Objects.requireNonNull(succeededAt, "succeededAt must not be null");
    status = PayoutStateMachine.transition(status, PayoutStateMachine.Trigger.SUCCESS);
    providerStatus = "SUCCESS";
    reservationHeld = false;
    version++;
  }

  public void markFailed(Instant failedAt) {
    Objects.requireNonNull(failedAt, "failedAt must not be null");
    status = PayoutStateMachine.transition(status, PayoutStateMachine.Trigger.FAILED);
    providerStatus = "FAILED";
    reservationHeld = false;
    version++;
  }

  public void markUnknown(Instant observedAt) {
    Objects.requireNonNull(observedAt, "observedAt must not be null");
    status = PayoutStateMachine.transition(status, PayoutStateMachine.Trigger.UNKNOWN);
    providerStatus = "UNKNOWN";
    unknownSince = observedAt;
    reservationHeld = true;
    version++;
  }

  public int recordProviderQuery(Instant queriedAt) {
    Objects.requireNonNull(queriedAt, "queriedAt must not be null");
    if (status != PayoutStatus.UNKNOWN) {
      throw new ApDomainException("AP_PAYOUT_QUERY_NOT_ALLOWED", "only UNKNOWN payout may be queried");
    }
    queryCount++;
    lastQueryAt = queriedAt;
    version++;
    return queryCount;
  }

  public void resolveSuccess(String providerTradeNo, Instant resolvedAt) {
    requireProviderTradeNo(providerTradeNo);
    Objects.requireNonNull(resolvedAt, "resolvedAt must not be null");
    status = PayoutStateMachine.transition(status, PayoutStateMachine.Trigger.QUERY_SUCCESS);
    providerStatus = "SUCCESS";
    lastQueryAt = resolvedAt;
    unknownSince = null;
    reservationHeld = false;
    version++;
  }

  public void resolveFailed(Instant resolvedAt) {
    Objects.requireNonNull(resolvedAt, "resolvedAt must not be null");
    status = PayoutStateMachine.transition(status, PayoutStateMachine.Trigger.QUERY_FAILED);
    providerStatus = "FAILED";
    lastQueryAt = resolvedAt;
    unknownSince = null;
    reservationHeld = false;
    version++;
  }

  public void close() {
    status = PayoutStateMachine.transition(status, PayoutStateMachine.Trigger.CLOSE);
    reservationHeld = false;
    version++;
  }

  public void recordLateSuccess(String providerTradeNo, Instant observedAt) {
    requireProviderTradeNo(providerTradeNo);
    Objects.requireNonNull(observedAt, "observedAt must not be null");
    if (status != PayoutStatus.FAILED && status != PayoutStatus.CLOSED) {
      throw new ApDomainException(
          "AP_LATE_SUCCESS_NOT_ALLOWED", "late success requires a locally failed or closed payout");
    }
    if (status == PayoutStatus.CLOSED) {
      status = PayoutStateMachine.transition(status, PayoutStateMachine.Trigger.LATE_SUCCESS);
    } else {
      status = PayoutStatus.SUCCESS;
    }
    providerStatus = "SUCCESS";
    lateSuccess = true;
    reservationHeld = false;
    lastQueryAt = observedAt;
    version++;
  }

  private void requireProviderTradeNo(String providerTradeNo) {
    if (providerTradeNo == null || providerTradeNo.isBlank()) {
      throw new IllegalArgumentException("providerTradeNo is required");
    }
  }

  public String payoutNo() { return payoutNo; }
  public long requestId() { return requestId; }
  public String channel() { return channel; }
  public String providerRequestNo() { return providerRequestNo; }
  public Money amount() { return amount; }
  public PayoutStatus status() { return status; }
  public String providerStatus() { return providerStatus; }
  public Instant unknownSince() { return unknownSince; }
  public Instant lastQueryAt() { return lastQueryAt; }
  public int queryCount() { return queryCount; }
  public int version() { return version; }
  public boolean reservationHeld() { return reservationHeld; }
  public boolean lateSuccess() { return lateSuccess; }
}
