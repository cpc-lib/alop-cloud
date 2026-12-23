package com.company.alop.agreement.domain.policy;

/** Masks PII/bank fields before persisting party snapshots. */
public final class SensitiveDataMasker {

  private SensitiveDataMasker() {}

  public static String maskPhone(String phone) {
    if (phone == null || phone.isBlank()) return phone;
    String value = phone.trim();
    if (value.length() <= 4) return "***";
    int keepPrefix = Math.min(3, value.length() - 4);
    return value.substring(0, keepPrefix) + "****" + value.substring(value.length() - 4);
  }

  public static String maskEmail(String email) {
    if (email == null || email.isBlank()) return email;
    int at = email.indexOf('@');
    if (at <= 0) return "***";
    if (at <= 2) return "***" + email.substring(at);
    return email.substring(0, 2) + "***" + email.substring(at);
  }

  public static String maskIdNumber(String idNumber) {
    if (idNumber == null || idNumber.isBlank()) return idNumber;
    String value = idNumber.trim();
    if (value.length() <= 4) return "****";
    return value.substring(0, Math.min(4, value.length() - 4)) + "**********"
        + value.substring(value.length() - 4);
  }

  public static String maskBankAccount(String account) {
    if (account == null || account.isBlank()) return account;
    String value = account.trim();
    if (value.length() <= 4) return "****";
    return "****" + value.substring(value.length() - 4);
  }
}
