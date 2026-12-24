package com.company.alop.invoice.domain.application;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.invoice.api.enums.InvoiceStatus;
import com.company.alop.invoice.domain.model.InvoiceErrors;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Invoice application aggregate root owning pre-issue lifecycle state and delivery mode snapshot.
 * Named {@code InvoiceApplicationRecord} to stay distinct from the Spring Boot bootstrap class.
 */
public final class InvoiceApplicationRecord {

  private final long id;
  private final long tenantId;
  private final String applicationNo;
  private final long customerId;
  private final String invoiceType;
  private final String title;
  private final BigDecimal requestedAmount;
  private final DeliveryMode deliveryMode;
  private final List<InvoiceApplicationItem> items;
  private InvoiceStatus status;
  private String providerRequestNo;
  private Instant submittedAt;
  private int version;

  private InvoiceApplicationRecord(
      long id,
      long tenantId,
      String applicationNo,
      long customerId,
      String invoiceType,
      String title,
      BigDecimal requestedAmount,
      DeliveryMode deliveryMode,
      List<InvoiceApplicationItem> items,
      InvoiceStatus status,
      String providerRequestNo,
      Instant submittedAt,
      int version) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0) {
      throw new IllegalArgumentException("id, tenantId and customerId must be positive");
    }
    if (applicationNo == null || applicationNo.isBlank()) {
      throw new IllegalArgumentException("applicationNo must not be blank");
    }
    if (invoiceType == null || invoiceType.isBlank()) {
      throw new IllegalArgumentException("invoiceType must not be blank");
    }
    if (title == null || title.isBlank()) {
      throw new IllegalArgumentException("title must not be blank");
    }
    if (requestedAmount == null || requestedAmount.signum() <= 0) {
      throw new IllegalArgumentException("requestedAmount must be positive");
    }
    if (version < 0) {
      throw new IllegalArgumentException("version must not be negative");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.applicationNo = applicationNo.trim();
    this.customerId = customerId;
    this.invoiceType = invoiceType.trim();
    this.title = title.trim();
    this.requestedAmount = requestedAmount.setScale(2, RoundingMode.HALF_UP);
    this.deliveryMode = deliveryMode == null ? DeliveryMode.NONE : deliveryMode;
    this.items = items == null ? List.of() : List.copyOf(items);
    this.status = Objects.requireNonNull(status, "status");
    this.providerRequestNo = providerRequestNo;
    this.submittedAt = submittedAt;
    this.version = version;
  }

  public static InvoiceApplicationRecord draft(
      long id,
      long tenantId,
      String applicationNo,
      long customerId,
      String invoiceType,
      String title,
      BigDecimal requestedAmount,
      DeliveryMode deliveryMode,
      List<InvoiceApplicationItem> items) {
    return new InvoiceApplicationRecord(
        id, tenantId, applicationNo, customerId, invoiceType, title,
        requestedAmount, deliveryMode, items, InvoiceStatus.DRAFT, null, null, 0);
  }

  public static InvoiceApplicationRecord reconstitute(
      long id,
      long tenantId,
      String applicationNo,
      long customerId,
      String invoiceType,
      String title,
      BigDecimal requestedAmount,
      DeliveryMode deliveryMode,
      List<InvoiceApplicationItem> items,
      InvoiceStatus status,
      String providerRequestNo,
      Instant submittedAt,
      int version) {
    return new InvoiceApplicationRecord(
        id, tenantId, applicationNo, customerId, invoiceType, title,
        requestedAmount, deliveryMode, items, status, providerRequestNo, submittedAt, version);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String applicationNo() { return applicationNo; }
  public long customerId() { return customerId; }
  public String invoiceType() { return invoiceType; }
  public String title() { return title; }
  public BigDecimal requestedAmount() { return requestedAmount; }
  public DeliveryMode deliveryMode() { return deliveryMode; }
  public List<InvoiceApplicationItem> items() { return items; }
  public InvoiceStatus status() { return status; }
  public String providerRequestNo() { return providerRequestNo; }
  public Instant submittedAt() { return submittedAt; }
  public int version() { return version; }

  public void submit(Instant now) {
    if (now == null) {
      throw new IllegalArgumentException("now must not be null");
    }
    move(InvoiceStatus.DRAFT, InvoiceStatus.SUBMITTED);
    this.submittedAt = now;
  }

  public void approve() {
    move(InvoiceStatus.SUBMITTED, InvoiceStatus.APPROVED);
  }

  public void requestIssue(String providerRequestNo) {
    if (providerRequestNo == null || providerRequestNo.isBlank()) {
      throw new BusinessException(InvoiceErrors.PROVIDER_RESULT_REQUIRED);
    }
    move(InvoiceStatus.APPROVED, InvoiceStatus.ISSUING);
    this.providerRequestNo = providerRequestNo.trim();
  }

  public void markIssued() {
    move(InvoiceStatus.ISSUING, InvoiceStatus.ISSUED);
  }

  public void markFailed() {
    move(InvoiceStatus.ISSUING, InvoiceStatus.FAILED);
  }

  public void markUnknown() {
    move(InvoiceStatus.ISSUING, InvoiceStatus.UNKNOWN);
  }

  public void resolveUnknownIssued() {
    move(InvoiceStatus.UNKNOWN, InvoiceStatus.ISSUED);
  }

  public void resolveUnknownFailed() {
    move(InvoiceStatus.UNKNOWN, InvoiceStatus.FAILED);
  }

  private void move(InvoiceStatus expected, InvoiceStatus target) {
    if (status != expected) {
      throw new BusinessException(InvoiceErrors.INVALID_STATE);
    }
    status = target;
    version++;
  }
}
