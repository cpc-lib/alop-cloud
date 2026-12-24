package com.company.alop.invoice.domain.application;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Line item belonging to an invoice application. */
public record InvoiceApplicationItem(
    int lineNo,
    String itemName,
    BigDecimal quantity,
    BigDecimal unitPrice,
    BigDecimal amount,
    BigDecimal taxRate,
    BigDecimal taxAmount) {

  public InvoiceApplicationItem {
    if (lineNo <= 0) {
      throw new IllegalArgumentException("lineNo must be positive");
    }
    if (itemName == null || itemName.isBlank()) {
      throw new IllegalArgumentException("itemName must not be blank");
    }
    if (quantity == null || quantity.signum() <= 0) {
      throw new IllegalArgumentException("quantity must be positive");
    }
    if (unitPrice == null || unitPrice.signum() <= 0) {
      throw new IllegalArgumentException("unitPrice must be positive");
    }
    if (amount == null || amount.signum() <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    if (taxRate == null || taxRate.signum() < 0) {
      throw new IllegalArgumentException("taxRate must be non-negative");
    }
    if (taxAmount == null || taxAmount.signum() < 0) {
      throw new IllegalArgumentException("taxAmount must be non-negative");
    }
    itemName = itemName.trim();
    amount = amount.setScale(2, RoundingMode.HALF_UP);
    taxAmount = taxAmount.setScale(2, RoundingMode.HALF_UP);
  }
}
