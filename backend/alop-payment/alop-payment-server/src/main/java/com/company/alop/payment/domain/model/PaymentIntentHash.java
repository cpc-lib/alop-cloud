package com.company.alop.payment.domain.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.List;
import java.util.HexFormat;

public record PaymentIntentHash(String value) {
  public PaymentIntentHash {
    if (value == null || !value.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("intentHash must be SHA-256 hex");
  }

  public static PaymentIntentHash calculate(long tenantId, long customerId, String currency, List<Target> targets) {
    if (tenantId <= 0 || customerId <= 0 || currency == null || targets == null || targets.isEmpty()) {
      throw new IllegalArgumentException("intent hash inputs are required");
    }
    String canonical = targets.stream().sorted(Comparator.comparing(Target::businessType).thenComparingLong(Target::businessId))
        .map(t -> t.businessType() + ":" + t.businessId() + ":" + t.expectedAmount().setScale(2).toPlainString())
        .collect(java.util.stream.Collectors.joining(","));
    return new PaymentIntentHash(sha256(tenantId + "|" + customerId + "|" + canonical + "|" + currency.trim().toUpperCase()));
  }

  public record Target(String businessType, long businessId, BigDecimal expectedAmount) {
    public Target {
      if (businessType == null || businessType.isBlank() || businessId <= 0 || expectedAmount == null
          || expectedAmount.compareTo(BigDecimal.ZERO) <= 0 || expectedAmount.scale() > 2) {
        throw new IllegalArgumentException("invalid payment intent target");
      }
    }
  }

  private static String sha256(String input) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 is unavailable", ex);
    }
  }
}
