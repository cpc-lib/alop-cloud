package com.company.alop.agreement.domain.resourcetransfer;

import com.company.alop.agreement.api.enums.ResourceTransferStatus;
import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** First-class resource transfer (change room) aggregate from RESOURCE-TRANSFER-SPEC.md. */
public class ResourceTransfer {

  private static final Map<ResourceTransferStatus, Set<ResourceTransferStatus>> ALLOWED = Map.ofEntries(
      Map.entry(ResourceTransferStatus.DRAFT, EnumSet.of(ResourceTransferStatus.QUOTED, ResourceTransferStatus.CANCELLED)),
      Map.entry(ResourceTransferStatus.QUOTED, EnumSet.of(ResourceTransferStatus.TARGET_HELD, ResourceTransferStatus.CANCELLED)),
      Map.entry(ResourceTransferStatus.TARGET_HELD, EnumSet.of(ResourceTransferStatus.PENDING_APPROVAL, ResourceTransferStatus.CANCELLED)),
      Map.entry(ResourceTransferStatus.PENDING_APPROVAL, EnumSet.of(ResourceTransferStatus.APPROVED, ResourceTransferStatus.CANCELLED)),
      Map.entry(ResourceTransferStatus.APPROVED, EnumSet.of(ResourceTransferStatus.WAITING_SIGNATURE, ResourceTransferStatus.CANCELLED)),
      Map.entry(ResourceTransferStatus.WAITING_SIGNATURE, EnumSet.of(ResourceTransferStatus.SCHEDULED, ResourceTransferStatus.CANCELLED)),
      Map.entry(ResourceTransferStatus.SCHEDULED, EnumSet.of(ResourceTransferStatus.EXECUTING, ResourceTransferStatus.CANCELLED)),
      Map.entry(ResourceTransferStatus.EXECUTING, EnumSet.of(ResourceTransferStatus.COMPLETED, ResourceTransferStatus.FAILED)),
      Map.entry(ResourceTransferStatus.COMPLETED, EnumSet.noneOf(ResourceTransferStatus.class)),
      Map.entry(ResourceTransferStatus.CANCELLED, EnumSet.noneOf(ResourceTransferStatus.class)),
      Map.entry(ResourceTransferStatus.FAILED, EnumSet.noneOf(ResourceTransferStatus.class)));

  private final long id;
  private final long tenantId;
  private final String transferNo;
  private final long agreementId;
  private final long customerId;
  private final long fromResourceUnitId;
  private final long toResourceUnitId;
  private final Instant requestedEffectiveAt;
  private final String reasonType;
  private final String reason;
  private final Instant createdAt;
  private Instant actualEffectiveAt;
  private BigDecimal priceDifference = BigDecimal.ZERO;
  private BigDecimal depositDifference = BigDecimal.ZERO;
  private String billingImpactStatus = "PENDING";
  private String workflowInstanceId;
  private ResourceTransferStatus status;
  private int version;

  private ResourceTransfer(
      long id, long tenantId, String transferNo, long agreementId, long customerId,
      long fromResourceUnitId, long toResourceUnitId, Instant requestedEffectiveAt,
      Instant actualEffectiveAt, String reasonType, String reason, BigDecimal priceDifference,
      BigDecimal depositDifference, String billingImpactStatus, ResourceTransferStatus status,
      String workflowInstanceId, int version, Instant createdAt) {
    this.id = id;
    this.tenantId = tenantId;
    this.transferNo = transferNo;
    this.agreementId = agreementId;
    this.customerId = customerId;
    this.fromResourceUnitId = fromResourceUnitId;
    this.toResourceUnitId = toResourceUnitId;
    this.requestedEffectiveAt = requestedEffectiveAt;
    this.actualEffectiveAt = actualEffectiveAt;
    this.reasonType = reasonType;
    this.reason = reason;
    this.priceDifference = priceDifference;
    this.depositDifference = depositDifference;
    this.billingImpactStatus = billingImpactStatus;
    this.status = status;
    this.workflowInstanceId = workflowInstanceId;
    this.version = version;
    this.createdAt = createdAt;
  }

  public static ResourceTransfer createDraft(
      long id, long tenantId, String transferNo, long agreementId, long customerId,
      long fromResourceUnitId, long toResourceUnitId, Instant requestedEffectiveAt,
      String reasonType, String reason, Instant now) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || customerId <= 0) {
      throw new IllegalArgumentException("Resource transfer identifiers must be positive");
    }
    if (transferNo == null || transferNo.isBlank()) {
      throw new IllegalArgumentException("transferNo must not be blank");
    }
    if (fromResourceUnitId <= 0 || toResourceUnitId <= 0) {
      throw new IllegalArgumentException("resource unit ids must be positive");
    }
    if (fromResourceUnitId == toResourceUnitId) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_SAME_RESOURCE);
    }
    if (requestedEffectiveAt == null || reasonType == null || reasonType.isBlank()) {
      throw new IllegalArgumentException("requestedEffectiveAt and reasonType are required");
    }
    Objects.requireNonNull(now, "now must not be null");
    return new ResourceTransfer(
        id, tenantId, transferNo.trim(), agreementId, customerId, fromResourceUnitId,
        toResourceUnitId, requestedEffectiveAt, null, reasonType.trim().toUpperCase(), reason,
        BigDecimal.ZERO, BigDecimal.ZERO, "PENDING", ResourceTransferStatus.DRAFT, null, 0, now);
  }

  public static ResourceTransfer rehydrate(
      long id, long tenantId, String transferNo, long agreementId, long customerId,
      long fromResourceUnitId, long toResourceUnitId, Instant requestedEffectiveAt,
      Instant actualEffectiveAt, String reasonType, String reason, BigDecimal priceDifference,
      BigDecimal depositDifference, String billingImpactStatus, ResourceTransferStatus status,
      String workflowInstanceId, int version, Instant createdAt) {
    return new ResourceTransfer(
        id, tenantId, transferNo, agreementId, customerId, fromResourceUnitId, toResourceUnitId,
        requestedEffectiveAt, actualEffectiveAt, reasonType, reason, priceDifference,
        depositDifference, billingImpactStatus, status, workflowInstanceId, version, createdAt);
  }

  public void quote(BigDecimal priceDifference, BigDecimal depositDifference, Instant now) {
    transition(ResourceTransferStatus.QUOTED, now);
    this.priceDifference = scale(priceDifference);
    this.depositDifference = scale(depositDifference);
  }

  public void holdTarget(Instant now) {
    transition(ResourceTransferStatus.TARGET_HELD, now);
  }

  public void requestApproval(Instant now) {
    transition(ResourceTransferStatus.PENDING_APPROVAL, now);
  }

  public void approve(String workflowInstanceId, Instant now) {
    transition(ResourceTransferStatus.APPROVED, now);
    this.workflowInstanceId = workflowInstanceId;
  }

  public void startSignature(Instant now) {
    transition(ResourceTransferStatus.WAITING_SIGNATURE, now);
  }

  public void schedule(Instant actualEffectiveAt, Instant now) {
    transition(ResourceTransferStatus.SCHEDULED, now);
    this.actualEffectiveAt = actualEffectiveAt;
  }

  public void startExecution(Instant now) {
    transition(ResourceTransferStatus.EXECUTING, now);
  }

  public void complete(Instant actualEffectiveAt, Instant now) {
    transition(ResourceTransferStatus.COMPLETED, now);
    if (actualEffectiveAt != null) this.actualEffectiveAt = actualEffectiveAt;
    this.billingImpactStatus = "APPLIED";
  }

  public void cancel(Instant now) {
    transition(ResourceTransferStatus.CANCELLED, now);
  }

  public void fail(Instant now) {
    transition(ResourceTransferStatus.FAILED, now);
  }

  public void markBillingImpact(String impactStatus) {
    this.billingImpactStatus = impactStatus == null ? "PENDING" : impactStatus.trim().toUpperCase();
  }

  private void transition(ResourceTransferStatus target, Instant now) {
    Set<ResourceTransferStatus> allowed = ALLOWED.getOrDefault(status, Set.of());
    if (!allowed.contains(target)) {
      throw new BusinessException(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE);
    }
    Objects.requireNonNull(now, "now must not be null");
    this.status = target;
    this.version++;
  }

  private static BigDecimal scale(BigDecimal value) {
    return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String transferNo() { return transferNo; }
  public long agreementId() { return agreementId; }
  public long customerId() { return customerId; }
  public long fromResourceUnitId() { return fromResourceUnitId; }
  public long toResourceUnitId() { return toResourceUnitId; }
  public Instant requestedEffectiveAt() { return requestedEffectiveAt; }
  public Instant actualEffectiveAt() { return actualEffectiveAt; }
  public String reasonType() { return reasonType; }
  public String reason() { return reason; }
  public BigDecimal priceDifference() { return priceDifference; }
  public BigDecimal depositDifference() { return depositDifference; }
  public String billingImpactStatus() { return billingImpactStatus; }
  public ResourceTransferStatus status() { return status; }
  public String workflowInstanceId() { return workflowInstanceId; }
  public int version() { return version; }
  public Instant createdAt() { return createdAt; }
}
