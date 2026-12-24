package com.company.alop.ap.domain.payouttransaction;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable audit record for outbound create/query/close requests sent to a payout channel.
 */
public record PayoutChannelRequest(
    long requestAuditId,
    long tenantId,
    String payoutNo,
    RequestType requestType,
    String channel,
    String providerRequestNo,
    String providerStatus,
    Instant recordedAt) {

  public enum RequestType {
    CREATE,
    QUERY,
    CLOSE
  }

  public PayoutChannelRequest {
    if (requestAuditId <= 0 || tenantId <= 0
        || payoutNo == null || payoutNo.isBlank()
        || requestType == null
        || channel == null || channel.isBlank()
        || providerRequestNo == null || providerRequestNo.isBlank()
        || providerStatus == null || providerStatus.isBlank()) {
      throw new IllegalArgumentException("payout channel request audit fields are required");
    }
    Objects.requireNonNull(recordedAt, "recordedAt must not be null");
    payoutNo = payoutNo.trim();
    channel = channel.trim();
    providerRequestNo = providerRequestNo.trim();
    providerStatus = providerStatus.trim();
  }
}
