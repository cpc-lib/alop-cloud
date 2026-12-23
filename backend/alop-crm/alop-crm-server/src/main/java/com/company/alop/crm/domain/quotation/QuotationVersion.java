package com.company.alop.crm.domain.quotation;

import com.company.alop.crm.api.enums.QuotationStatus;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Versioned quotation snapshot with frozen amounts once approved/sent. */
public class QuotationVersion {

  public long id;
  public long tenantId;
  public long quotationId;
  public int versionNo;
  public String currency;
  public Instant validFrom;
  public Instant validUntil;
  public BigDecimal subtotalAmount;
  public BigDecimal discountAmount;
  public BigDecimal totalAmount;
  public BigDecimal depositAmount;
  public Integer billingCycleMonths;
  public QuotationStatus status;
  public String approvalInstanceId;
  public long createdBy;
  public Instant createdAt;
  public final List<QuotationItem> items = new ArrayList<>();

  public static QuotationVersion create(
      long id, long tenantId, long quotationId, int versionNo, String currency,
      Instant validFrom, Instant validUntil, BigDecimal depositAmount,
      Integer billingCycleMonths, long createdBy, List<QuotationItem> items, Instant now) {
    if (id <= 0 || tenantId <= 0 || quotationId <= 0 || versionNo <= 0 || createdBy <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (currency == null || currency.length() != 3) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(validFrom, "validFrom must not be null");
    Objects.requireNonNull(validUntil, "validUntil must not be null");
    if (!validFrom.isBefore(validUntil)) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (items == null || items.isEmpty()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    BigDecimal subtotal = BigDecimal.ZERO;
    BigDecimal discount = BigDecimal.ZERO;
    BigDecimal total = BigDecimal.ZERO;
    for (QuotationItem item : items) {
      subtotal = subtotal.add(item.quantity.multiply(item.unitPrice));
      discount = discount.add(item.discountAmount);
      total = total.add(item.finalAmount);
    }
    BigDecimal deposit = depositAmount == null ? BigDecimal.ZERO : depositAmount;
    if (deposit.signum() < 0 || deposit.compareTo(total) > 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    QuotationVersion v = new QuotationVersion();
    v.id = id;
    v.tenantId = tenantId;
    v.quotationId = quotationId;
    v.versionNo = versionNo;
    v.currency = currency.toUpperCase();
    v.validFrom = validFrom;
    v.validUntil = validUntil;
    v.subtotalAmount = subtotal;
    v.discountAmount = discount;
    v.totalAmount = total;
    v.depositAmount = deposit;
    v.billingCycleMonths = billingCycleMonths;
    v.status = QuotationStatus.DRAFT;
    v.createdBy = createdBy;
    v.createdAt = now;
    v.items.addAll(items);
    return v;
  }

  public static QuotationVersion rehydrate(
      long id, long tenantId, long quotationId, int versionNo, String currency,
      Instant validFrom, Instant validUntil, BigDecimal subtotalAmount, BigDecimal discountAmount,
      BigDecimal totalAmount, BigDecimal depositAmount, Integer billingCycleMonths,
      QuotationStatus status, String approvalInstanceId, long createdBy, Instant createdAt,
      List<QuotationItem> items) {
    QuotationVersion v = new QuotationVersion();
    v.id = id;
    v.tenantId = tenantId;
    v.quotationId = quotationId;
    v.versionNo = versionNo;
    v.currency = currency;
    v.validFrom = validFrom;
    v.validUntil = validUntil;
    v.subtotalAmount = subtotalAmount;
    v.discountAmount = discountAmount;
    v.totalAmount = totalAmount;
    v.depositAmount = depositAmount;
    v.billingCycleMonths = billingCycleMonths;
    v.status = status;
    v.approvalInstanceId = approvalInstanceId;
    v.createdBy = createdBy;
    v.createdAt = createdAt;
    if (items != null) {
      v.items.addAll(items);
    }
    return v;
  }

  public void submitForApproval() {
    requireStatus(QuotationStatus.DRAFT);
    status = QuotationStatus.PENDING_APPROVAL;
  }

  public void approve(String approvalInstanceId) {
    requireStatus(QuotationStatus.PENDING_APPROVAL);
    this.approvalInstanceId = approvalInstanceId;
    status = QuotationStatus.APPROVED;
  }

  public void rejectApproval() {
    requireStatus(QuotationStatus.PENDING_APPROVAL);
    status = QuotationStatus.DRAFT;
  }

  public void send(Instant now) {
    requireStatus(QuotationStatus.APPROVED);
    if (now != null && now.isAfter(validUntil)) {
      throw new BusinessException(CrmErrors.QUOTATION_EXPIRED);
    }
    status = QuotationStatus.SENT;
  }

  public void accept(Instant now) {
    requireStatus(QuotationStatus.SENT);
    if (now != null && now.isAfter(validUntil)) {
      throw new BusinessException(CrmErrors.QUOTATION_EXPIRED);
    }
    status = QuotationStatus.ACCEPTED;
  }

  public void reject() {
    requireStatus(QuotationStatus.SENT);
    status = QuotationStatus.REJECTED;
  }

  public boolean expireIfDue(Instant now) {
    if (status == QuotationStatus.SENT && now != null && now.isAfter(validUntil)) {
      status = QuotationStatus.EXPIRED;
      return true;
    }
    return false;
  }

  public boolean isImmutable() {
    return status != QuotationStatus.DRAFT;
  }

  private void requireStatus(QuotationStatus expected) {
    if (status != expected) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
  }
}
