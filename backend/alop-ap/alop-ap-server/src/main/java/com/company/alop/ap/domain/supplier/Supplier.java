package com.company.alop.ap.domain.supplier;

import com.company.alop.ap.api.enums.SupplierStatus;
import com.company.alop.ap.api.enums.SupplierType;
import com.company.alop.ap.domain.model.ApDomainException;
import java.time.Instant;
import java.util.Objects;

/**
 * Supplier aggregate root representing an AP counterparty.
 * Bank accounts are stored only as ciphertext + hash (never plaintext); supplierNo is immutable.
 */
public final class Supplier {
  private final long id;
  private final long tenantId;
  private final String supplierNo;
  private String supplierName;
  private final SupplierType supplierType;
  private String taxNo;
  private SupplierBankAccount bankAccount;
  private SupplierStatus status;
  private int version;
  private final Instant createdAt;
  private Instant updatedAt;

  private Supplier(
      long id,
      long tenantId,
      String supplierNo,
      String supplierName,
      SupplierType supplierType,
      String taxNo,
      SupplierBankAccount bankAccount,
      SupplierStatus status,
      int version,
      Instant createdAt,
      Instant updatedAt) {
    if (id <= 0 || tenantId <= 0
        || supplierNo == null || supplierNo.isBlank()
        || supplierName == null || supplierName.isBlank()
        || supplierType == null
        || status == null
        || version < 0) {
      throw new IllegalArgumentException("supplier identity, name, type, and status are required");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.supplierNo = supplierNo.trim();
    this.supplierName = supplierName.trim();
    this.supplierType = supplierType;
    this.taxNo = normalizeOptional(taxNo);
    this.bankAccount = bankAccount;
    this.status = status;
    this.version = version;
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
  }

  public static Supplier create(
      long id,
      long tenantId,
      String supplierNo,
      String supplierName,
      SupplierType supplierType,
      String taxNo,
      SupplierBankAccount bankAccount,
      Instant now) {
    return new Supplier(
        id, tenantId, supplierNo, supplierName, supplierType, taxNo, bankAccount,
        SupplierStatus.ACTIVE, 0, now, now);
  }

  public static Supplier restore(
      long id,
      long tenantId,
      String supplierNo,
      String supplierName,
      SupplierType supplierType,
      String taxNo,
      SupplierBankAccount bankAccount,
      SupplierStatus status,
      int version,
      Instant createdAt,
      Instant updatedAt) {
    return new Supplier(
        id, tenantId, supplierNo, supplierName, supplierType, taxNo, bankAccount,
        status, version, createdAt, updatedAt);
  }

  public void updateBankAccount(SupplierBankAccount newBankAccount, Instant now) {
    Objects.requireNonNull(newBankAccount, "bankAccount must not be null");
    Objects.requireNonNull(now, "now must not be null");
    this.bankAccount = newBankAccount;
    this.updatedAt = now;
    this.version++;
  }

  public void rename(String newSupplierName, Instant now) {
    if (newSupplierName == null || newSupplierName.isBlank()) {
      throw new IllegalArgumentException("supplierName must not be blank");
    }
    Objects.requireNonNull(now, "now must not be null");
    this.supplierName = newSupplierName.trim();
    this.updatedAt = now;
    this.version++;
  }

  public void updateTaxNo(String newTaxNo, Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    this.taxNo = normalizeOptional(newTaxNo);
    this.updatedAt = now;
    this.version++;
  }

  public void deactivate(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (status == SupplierStatus.INACTIVE) {
      throw new ApDomainException("AP_SUPPLIER_ALREADY_INACTIVE", "supplier is already inactive");
    }
    this.status = SupplierStatus.INACTIVE;
    this.updatedAt = now;
    this.version++;
  }

  public void activate(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (status == SupplierStatus.ACTIVE) {
      throw new ApDomainException("AP_SUPPLIER_ALREADY_ACTIVE", "supplier is already active");
    }
    this.status = SupplierStatus.ACTIVE;
    this.updatedAt = now;
    this.version++;
  }

  public void requireActive() {
    if (status != SupplierStatus.ACTIVE) {
      throw new ApDomainException("AP_SUPPLIER_INACTIVE", "supplier must be ACTIVE");
    }
  }

  private static String normalizeOptional(String value) {
    return (value == null || value.isBlank()) ? null : value.trim();
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String supplierNo() { return supplierNo; }
  public String supplierName() { return supplierName; }
  public SupplierType supplierType() { return supplierType; }
  public String taxNo() { return taxNo; }
  public SupplierBankAccount bankAccount() { return bankAccount; }
  public String bankName() { return bankAccount == null ? null : bankAccount.bankName(); }
  public String bankAccountCiphertext() { return bankAccount == null ? null : bankAccount.ciphertext(); }
  public String bankAccountHash() { return bankAccount == null ? null : bankAccount.hash(); }
  public SupplierStatus status() { return status; }
  public int version() { return version; }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
}
