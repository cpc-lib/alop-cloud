package com.company.alop.ap.domain.supplier;

import com.company.alop.ap.domain.model.ApDomainException;

/**
 * Tokenized supplier bank account value object.
 * Plaintext bank account numbers must never be stored in AP.
 */
public record SupplierBankAccount(String bankName, String ciphertext, String hash) {
  public SupplierBankAccount {
    if (bankName == null || bankName.isBlank()) {
      throw new IllegalArgumentException("bankName is required");
    }
    if (ciphertext == null || ciphertext.isBlank() || hash == null || hash.isBlank()) {
      throw new ApDomainException(
          "AP_BANK_ACCOUNT_FORBIDDEN", "bank account must be stored as ciphertext and hash");
    }
    if (ciphertext.trim().matches("\\d{12,24}")) {
      throw new ApDomainException(
          "AP_BANK_ACCOUNT_FORBIDDEN", "plaintext bank account number is forbidden");
    }
    bankName = bankName.trim();
    ciphertext = ciphertext.trim();
    hash = hash.trim();
  }
}
