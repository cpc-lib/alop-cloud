package com.company.alop.billing.domain.bill;

import com.company.alop.billing.api.enums.BillStatus;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class Bill {
  private final long id;
  private final long tenantId;
  private final String billNo;
  private final long agreementId;
  private final long customerId;
  private final Instant periodStart;
  private final Instant periodEnd;
  private final LocalDate dueDate;
  private final List<BillItem> items = new ArrayList<>();
  private BillStatus status = BillStatus.DRAFT;
  private int version;

  public Bill(long id, long tenantId, String billNo, long agreementId, long customerId,
      Instant periodStart, Instant periodEnd, LocalDate dueDate) {
    if (id <= 0 || tenantId <= 0 || billNo == null || billNo.isBlank() || agreementId <= 0
        || customerId <= 0 || periodStart == null || periodEnd == null || !periodStart.isBefore(periodEnd)
        || dueDate == null) {
      throw new BillingDomainException("BILL_INVALID", "Bill fields are invalid");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.billNo = billNo.trim();
    this.agreementId = agreementId;
    this.customerId = customerId;
    this.periodStart = periodStart;
    this.periodEnd = periodEnd;
    this.dueDate = dueDate;
  }

  public void addItem(BillItem item) {
    if (status != BillStatus.DRAFT) {
      throw new BillingDomainException("BILL_ITEM_APPEND_FORBIDDEN", "Only draft bills accept items");
    }
    if (item == null || item.tenantId() != tenantId) {
      throw new BillingDomainException("BILL_ITEM_TENANT_MISMATCH", "Bill item tenant does not match bill");
    }
    items.add(item);
  }

  public void issue() {
    if (status != BillStatus.DRAFT || items.isEmpty()) {
      throw new BillingDomainException("BILL_ISSUE_INVALID_STATE", "A draft bill with items is required");
    }
    status = BillStatus.ISSUED;
    version++;
  }

  public void cancel() {
    if (status != BillStatus.DRAFT && status != BillStatus.ISSUED) {
      throw new BillingDomainException("BILL_CANCEL_INVALID_STATE", "Bill cannot be cancelled");
    }
    status = BillStatus.CANCELLED;
    version++;
  }

  public void close() {
    if (status != BillStatus.ISSUED) {
      throw new BillingDomainException("BILL_CLOSE_INVALID_STATE", "Only issued bills can be closed");
    }
    status = BillStatus.CLOSED;
    version++;
  }

  public BigDecimal originalAmount() {
    return items.stream().map(BillItem::originalAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
  }

  public BigDecimal adjustmentAmount() {
    return items.stream().map(BillItem::discountAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
  }

  public BigDecimal payableAmount() {
    return items.stream().map(BillItem::finalAmount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String billNo() { return billNo; }
  public long agreementId() { return agreementId; }
  public long customerId() { return customerId; }
  public Instant periodStart() { return periodStart; }
  public Instant periodEnd() { return periodEnd; }
  public LocalDate dueDate() { return dueDate; }
  public BillStatus status() { return status; }
  public int version() { return version; }
  public List<BillItem> items() { return Collections.unmodifiableList(items); }
}
