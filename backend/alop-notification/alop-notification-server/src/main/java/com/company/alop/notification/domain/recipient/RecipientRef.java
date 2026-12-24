package com.company.alop.notification.domain.recipient;

import java.util.Objects;

/**
 * Log-safe recipient reference holding an encrypted/external ref, hash, and masked display value.
 */
public record RecipientRef(
    String recipientRefType,
    Long recipientRefId,
    String addressHash,
    String maskedAddress) {

  public RecipientRef {
    if (recipientRefType == null || recipientRefType.isBlank()) {
      throw new IllegalArgumentException("recipientRefType must not be blank");
    }
    recipientRefType = recipientRefType.trim().toUpperCase();
    Objects.requireNonNull(addressHash, "addressHash must not be null");
  }

  public String logicalRef() {
    return recipientRefId != null
        ? recipientRefType + ":" + recipientRefId
        : recipientRefType + ":" + addressHash;
  }

  @Override
  public String toString() {
    return "RecipientRef[type=" + recipientRefType
        + ", id=" + recipientRefId
        + ", masked=" + (maskedAddress == null ? "****" : maskedAddress) + "]";
  }
}
