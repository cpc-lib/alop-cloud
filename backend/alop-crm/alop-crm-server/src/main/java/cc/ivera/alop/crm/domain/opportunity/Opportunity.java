package cc.ivera.alop.crm.domain.opportunity;

import cc.ivera.alop.crm.api.enums.OpportunityStage;
import cc.ivera.alop.crm.domain.model.CrmErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** CRM opportunity aggregate root. */
public class Opportunity {

  public long id;
  public long tenantId;
  public String opportunityNo;
  public long customerId;
  public String opportunityType;
  public BigDecimal budgetMin;
  public BigDecimal budgetMax;
  public BigDecimal requiredAreaMin;
  public BigDecimal requiredAreaMax;
  public Instant expectedStart;
  public Instant expectedEnd;
  public String preferredRegion;
  public Long ownerUserId;
  public OpportunityStage stage;
  public Instant stageEnterAt;
  public String lostReasonCode;
  public String lostReason;
  public int version;
  public transient int persistedVersion;

  public static Opportunity create(
      long id, long tenantId, String opportunityNo, long customerId, String opportunityType,
      BigDecimal budgetMin, BigDecimal budgetMax, Instant expectedStart, Instant expectedEnd,
      String preferredRegion, Long ownerUserId, Instant now) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (opportunityNo == null || opportunityNo.isBlank()
        || opportunityType == null || opportunityType.isBlank()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (budgetMin != null && budgetMax != null && budgetMin.compareTo(budgetMax) > 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(now, "now must not be null");
    Opportunity o = new Opportunity();
    o.id = id;
    o.tenantId = tenantId;
    o.opportunityNo = opportunityNo.trim();
    o.customerId = customerId;
    o.opportunityType = opportunityType.trim();
    o.budgetMin = budgetMin;
    o.budgetMax = budgetMax;
    o.expectedStart = expectedStart;
    o.expectedEnd = expectedEnd;
    o.preferredRegion = preferredRegion;
    o.ownerUserId = ownerUserId;
    o.stage = OpportunityStage.NEW;
    o.stageEnterAt = now;
    o.version = 0;
    return o;
  }

  public static Opportunity rehydrate(
      long id, long tenantId, String opportunityNo, long customerId, String opportunityType,
      BigDecimal budgetMin, BigDecimal budgetMax, BigDecimal requiredAreaMin,
      BigDecimal requiredAreaMax, Instant expectedStart, Instant expectedEnd,
      String preferredRegion, Long ownerUserId, OpportunityStage stage, Instant stageEnterAt,
      String lostReasonCode, String lostReason, int version) {
    Opportunity o = new Opportunity();
    o.id = id;
    o.tenantId = tenantId;
    o.opportunityNo = opportunityNo;
    o.customerId = customerId;
    o.opportunityType = opportunityType;
    o.budgetMin = budgetMin;
    o.budgetMax = budgetMax;
    o.requiredAreaMin = requiredAreaMin;
    o.requiredAreaMax = requiredAreaMax;
    o.expectedStart = expectedStart;
    o.expectedEnd = expectedEnd;
    o.preferredRegion = preferredRegion;
    o.ownerUserId = ownerUserId;
    o.stage = stage;
    o.stageEnterAt = stageEnterAt;
    o.lostReasonCode = lostReasonCode;
    o.lostReason = lostReason;
    o.version = version;
    o.persistedVersion = version;
    return o;
  }

  public OpportunityStage moveTo(OpportunityStage target, String lostCode, String lostText, Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    OpportunityStage from = this.stage;
    this.stage = OpportunityStateMachine.transition(from, target);
    if (target == OpportunityStage.LOST) {
      if (lostCode == null || lostCode.isBlank()) {
        throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
      }
      this.lostReasonCode = lostCode.trim();
      this.lostReason = lostText;
    } else {
      this.lostReasonCode = null;
      this.lostReason = null;
    }
    this.stageEnterAt = now;
    this.version++;
    return from;
  }

  public OpportunityStage reopen(Instant now) {
    if (stage != OpportunityStage.LOST) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    return moveTo(OpportunityStage.QUALIFIED, null, null, now);
  }

  public OpportunityStage moveToNext(Instant now) {
    OpportunityStage next = switch (stage) {
      case NEW -> OpportunityStage.QUALIFIED;
      case QUALIFIED -> OpportunityStage.MATCHING;
      case MATCHING -> OpportunityStage.VIEWING;
      case VIEWING -> OpportunityStage.QUOTATION;
      case QUOTATION -> OpportunityStage.NEGOTIATION;
      case NEGOTIATION -> OpportunityStage.RESERVATION;
      case RESERVATION -> OpportunityStage.CONTRACTING;
      case CONTRACTING -> OpportunityStage.WON;
      default -> throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    };
    return moveTo(next, null, null, now);
  }
}
