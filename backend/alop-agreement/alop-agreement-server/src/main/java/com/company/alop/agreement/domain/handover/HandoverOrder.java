package com.company.alop.agreement.domain.handover;

import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Handover order aggregate (MOVE_IN/MOVE_OUT) with signed checklist items. */
public class HandoverOrder {

  public enum Status { PLANNED, IN_PROGRESS, COMPLETED, CANCELLED }

  private final long id;
  private final long tenantId;
  private final String handoverNo;
  private final long agreementId;
  private final String handoverType;
  private final Instant plannedAt;
  private Instant completedAt;
  private Status status;
  private Long signedFileId;
  private final List<HandoverItem> items = new ArrayList<>();

  private HandoverOrder(
      long id, long tenantId, String handoverNo, long agreementId, String handoverType,
      Instant plannedAt, Instant completedAt, Status status, Long signedFileId) {
    this.id = id;
    this.tenantId = tenantId;
    this.handoverNo = handoverNo;
    this.agreementId = agreementId;
    this.handoverType = handoverType;
    this.plannedAt = plannedAt;
    this.completedAt = completedAt;
    this.status = status;
    this.signedFileId = signedFileId;
  }

  public static HandoverOrder create(
      long id, long tenantId, String handoverNo, long agreementId, String handoverType,
      Instant plannedAt) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0) {
      throw new IllegalArgumentException("Handover identifiers must be positive");
    }
    if (handoverNo == null || handoverNo.isBlank()) {
      throw new IllegalArgumentException("handoverNo must not be blank");
    }
    String type = handoverType == null ? "" : handoverType.trim().toUpperCase();
    if (!"MOVE_IN".equals(type) && !"MOVE_OUT".equals(type)) {
      throw new IllegalArgumentException("handoverType must be MOVE_IN or MOVE_OUT");
    }
    return new HandoverOrder(id, tenantId, handoverNo.trim(), agreementId, type, plannedAt,
        null, Status.PLANNED, null);
  }

  public static HandoverOrder rehydrate(
      long id, long tenantId, String handoverNo, long agreementId, String handoverType,
      Instant plannedAt, Instant completedAt, Status status, Long signedFileId,
      List<HandoverItem> items) {
    HandoverOrder order = new HandoverOrder(
        id, tenantId, handoverNo, agreementId, handoverType, plannedAt, completedAt, status,
        signedFileId);
    if (items != null) order.items.addAll(items);
    return order;
  }

  public void start(Instant now) {
    if (status != Status.PLANNED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_HANDOVER_INVALID);
    }
    Objects.requireNonNull(now, "now must not be null");
    this.status = Status.IN_PROGRESS;
  }

  public void addItem(HandoverItem item) {
    Objects.requireNonNull(item, "item must not be null");
    if (status == Status.COMPLETED || status == Status.CANCELLED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_HANDOVER_INVALID);
    }
    if (item.handoverOrderId() != id) {
      throw new IllegalArgumentException("Handover item order id mismatch");
    }
    if (item.tenantId() != tenantId) {
      throw new IllegalArgumentException("Handover item tenant mismatch");
    }
    items.add(item);
  }

  public void complete(long signedFileId, Instant now) {
    if (status != Status.PLANNED && status != Status.IN_PROGRESS) {
      throw new BusinessException(AgreementErrors.AGREEMENT_HANDOVER_INVALID);
    }
    if (signedFileId <= 0 || items.isEmpty()) {
      throw new BusinessException(AgreementErrors.AGREEMENT_HANDOVER_INVALID);
    }
    this.signedFileId = signedFileId;
    this.completedAt = Objects.requireNonNull(now, "now must not be null");
    this.status = Status.COMPLETED;
  }

  public void cancel() {
    if (status == Status.COMPLETED || status == Status.CANCELLED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_HANDOVER_INVALID);
    }
    this.status = Status.CANCELLED;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String handoverNo() { return handoverNo; }
  public long agreementId() { return agreementId; }
  public String handoverType() { return handoverType; }
  public Instant plannedAt() { return plannedAt; }
  public Instant completedAt() { return completedAt; }
  public Status status() { return status; }
  public Long signedFileId() { return signedFileId; }
  public List<HandoverItem> items() { return List.copyOf(items); }
}
