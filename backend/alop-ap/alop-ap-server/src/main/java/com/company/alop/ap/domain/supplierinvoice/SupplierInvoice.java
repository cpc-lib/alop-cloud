package com.company.alop.ap.domain.supplierinvoice;

import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Supplier invoice aggregate enforcing one-time verification and payable linkage (INV-AP-4).
 */
public final class SupplierInvoice {
  private final long id;
  private final long tenantId;
  private final String invoiceNo;
  private final long supplierId;
  private final Money amount;
  private final LocalDate dueDate;
  private SupplierInvoiceStatus status;
  private Long payableId;
  private String rejectionReason;
  private int version;
  private final Instant createdAt;
  private Instant updatedAt;

  private SupplierInvoice(
      long id,
      long tenantId,
      String invoiceNo,
      long supplierId,
      Money amount,
      LocalDate dueDate,
      SupplierInvoiceStatus status,
      Long payableId,
      String rejectionReason,
      int version,
      Instant createdAt,
      Instant updatedAt) {
    if (id <= 0 || tenantId <= 0 || supplierId <= 0
        || invoiceNo == null || invoiceNo.isBlank()
        || amount == null || !amount.isPositive()
        || dueDate == null
        || status == null
        || version < 0) {
      throw new IllegalArgumentException("supplier invoice fields are invalid");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.invoiceNo = invoiceNo.trim();
    this.supplierId = supplierId;
    this.amount = amount;
    this.dueDate = dueDate;
    this.status = status;
    this.payableId = payableId;
    this.rejectionReason = rejectionReason;
    this.version = version;
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
  }

  public static SupplierInvoice receive(
      long id,
      long tenantId,
      String invoiceNo,
      long supplierId,
      Money amount,
      LocalDate dueDate,
      Instant now) {
    return new SupplierInvoice(
        id, tenantId, invoiceNo, supplierId, amount, dueDate,
        SupplierInvoiceStatus.RECEIVED, null, null, 0, now, now);
  }

  public void verify(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (status != SupplierInvoiceStatus.RECEIVED) {
      throw new ApDomainException("AP_INVOICE_INVALID_STATE", "only RECEIVED invoice can be verified");
    }
    this.status = SupplierInvoiceStatus.VERIFIED;
    this.updatedAt = now;
    this.version++;
  }

  public void linkPayable(long payableId, Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (payableId <= 0) {
      throw new IllegalArgumentException("payableId must be positive");
    }
    if (status == SupplierInvoiceStatus.PAYABLE_CREATED) {
      throw new ApDomainException(
          "AP_PAYABLE_ALREADY_CONSUMED", "supplier invoice already linked to a payable");
    }
    if (status != SupplierInvoiceStatus.VERIFIED) {
      throw new ApDomainException(
          "AP_INVOICE_INVALID_STATE", "only VERIFIED invoice can create a payable");
    }
    this.payableId = payableId;
    this.status = SupplierInvoiceStatus.PAYABLE_CREATED;
    this.updatedAt = now;
    this.version++;
  }

  public void reject(String reason, Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("rejection reason is required");
    }
    if (status == SupplierInvoiceStatus.PAYABLE_CREATED || status == SupplierInvoiceStatus.REJECTED) {
      throw new ApDomainException(
          "AP_INVOICE_INVALID_STATE", "invoice cannot be rejected in state " + status);
    }
    this.rejectionReason = reason.trim();
    this.status = SupplierInvoiceStatus.REJECTED;
    this.updatedAt = now;
    this.version++;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String invoiceNo() { return invoiceNo; }
  public long supplierId() { return supplierId; }
  public Money amount() { return amount; }
  public LocalDate dueDate() { return dueDate; }
  public SupplierInvoiceStatus status() { return status; }
  public Long payableId() { return payableId; }
  public String rejectionReason() { return rejectionReason; }
  public int version() { return version; }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
}
