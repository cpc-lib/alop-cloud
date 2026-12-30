package cc.ivera.alop.crm.infrastructure.persistence.converter;

import cc.ivera.alop.crm.api.enums.CustomerStatus;
import cc.ivera.alop.crm.api.enums.LeadStatus;
import cc.ivera.alop.crm.api.enums.OpportunityStage;
import cc.ivera.alop.crm.api.enums.QuotationStatus;
import cc.ivera.alop.crm.api.enums.ViewingStatus;
import cc.ivera.alop.crm.domain.activity.CrmActivity;
import cc.ivera.alop.crm.domain.assignment.OwnershipHistory;
import cc.ivera.alop.crm.domain.customer.Customer;
import cc.ivera.alop.crm.domain.customer.CustomerMergeRecord;
import cc.ivera.alop.crm.domain.lead.Lead;
import cc.ivera.alop.crm.domain.opportunity.Opportunity;
import cc.ivera.alop.crm.domain.opportunity.OpportunityStageHistory;
import cc.ivera.alop.crm.domain.quotation.Quotation;
import cc.ivera.alop.crm.domain.quotation.QuotationItem;
import cc.ivera.alop.crm.domain.quotation.QuotationVersion;
import cc.ivera.alop.crm.domain.task.CrmTask;
import cc.ivera.alop.crm.domain.viewing.Viewing;
import cc.ivera.alop.crm.infrastructure.persistence.entity.CrmActivityEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.CrmTaskEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.CustomerEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.CustomerMergeRecordEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.LeadEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.OpportunityEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.OpportunityStageHistoryEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.OwnershipHistoryEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.QuotationEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.QuotationItemEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.QuotationVersionEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.ViewingEntity;
import java.util.List;

/** Converts CRM aggregates and persistence entities. */
public final class CrmConverter {

  private CrmConverter() {}

  public static LeadEntity toEntity(Lead l) {
    LeadEntity e = new LeadEntity();
    e.id = l.id;
    e.tenantId = l.tenantId;
    e.leadNo = l.leadNo;
    e.source = l.source;
    e.name = l.name;
    e.phoneCiphertext = l.phoneCiphertext;
    e.phoneHash = l.phoneHash;
    e.email = l.email;
    e.company = l.company;
    e.requirement = l.requirement;
    e.ownerUserId = l.ownerUserId;
    e.ownerTeamId = l.ownerTeamId;
    e.status = l.status.name();
    e.firstContactDueAt = l.firstContactDueAt;
    e.firstContactAt = l.firstContactAt;
    e.version = l.version;
    e.expectedVersion = l.persistedVersion;
    e.createdAt = l.createdAt;
    e.updatedAt = l.updatedAt;
    return e;
  }

  public static Lead toDomain(LeadEntity e) {
    return Lead.rehydrate(e.id, e.tenantId, e.leadNo, e.source, e.name, e.phoneCiphertext,
        e.phoneHash, e.email, e.company, e.requirement, e.ownerUserId, e.ownerTeamId,
        LeadStatus.valueOf(e.status), e.firstContactDueAt, e.firstContactAt, e.version,
        e.createdAt, e.updatedAt);
  }

  public static CustomerEntity toEntity(Customer c) {
    CustomerEntity e = new CustomerEntity();
    e.id = c.id;
    e.tenantId = c.tenantId;
    e.customerNo = c.customerNo;
    e.customerType = c.customerType;
    e.customerName = c.customerName;
    e.phoneCiphertext = c.phoneCiphertext;
    e.phoneHash = c.phoneHash;
    e.email = c.email;
    e.companyName = c.companyName;
    e.source = c.source;
    e.customerLevel = c.customerLevel;
    e.creditLevel = c.creditLevel;
    e.ownerUserId = c.ownerUserId;
    e.ownerTeamId = c.ownerTeamId;
    e.status = c.status.name();
    e.mergedToCustomerId = c.mergedToCustomerId;
    e.version = c.version;
    e.expectedVersion = c.persistedVersion;
    e.createdAt = c.createdAt;
    e.updatedAt = c.updatedAt;
    e.emailVerifiedAt = c.emailVerifiedAt;
    e.phoneVerifiedAt = c.phoneVerifiedAt;
    return e;
  }

  public static Customer toDomain(CustomerEntity e) {
    return Customer.rehydrate(e.id, e.tenantId, e.customerNo, e.customerType, e.customerName,
        e.phoneCiphertext, e.phoneHash, e.email, e.companyName, e.source, e.customerLevel,
        e.creditLevel, e.ownerUserId, e.ownerTeamId, CustomerStatus.valueOf(e.status),
        e.mergedToCustomerId, e.version, e.createdAt, e.updatedAt, e.emailVerifiedAt,
        e.phoneVerifiedAt);
  }

  public static OwnershipHistory toDomain(OwnershipHistoryEntity e) {
    return new OwnershipHistory(e.id, e.tenantId, e.customerId, e.oldOwnerId, e.newOwnerId,
        e.reason, e.changedBy, e.changedAt);
  }

  public static CustomerMergeRecord toDomain(CustomerMergeRecordEntity e) {
    return new CustomerMergeRecord(e.id, e.tenantId, e.sourceCustomerId, e.targetCustomerId,
        e.mergeSnapshot, e.mergedBy, e.mergedAt);
  }

  public static OpportunityEntity toEntity(Opportunity o) {
    OpportunityEntity e = new OpportunityEntity();
    e.id = o.id;
    e.tenantId = o.tenantId;
    e.opportunityNo = o.opportunityNo;
    e.customerId = o.customerId;
    e.opportunityType = o.opportunityType;
    e.budgetMin = o.budgetMin;
    e.budgetMax = o.budgetMax;
    e.requiredAreaMin = o.requiredAreaMin;
    e.requiredAreaMax = o.requiredAreaMax;
    e.expectedStart = o.expectedStart;
    e.expectedEnd = o.expectedEnd;
    e.preferredRegion = o.preferredRegion;
    e.ownerUserId = o.ownerUserId;
    e.stage = o.stage.name();
    e.stageEnterAt = o.stageEnterAt;
    e.lostReasonCode = o.lostReasonCode;
    e.lostReason = o.lostReason;
    e.version = o.version;
    e.expectedVersion = o.persistedVersion;
    return e;
  }

  public static Opportunity toDomain(OpportunityEntity e) {
    return Opportunity.rehydrate(e.id, e.tenantId, e.opportunityNo, e.customerId,
        e.opportunityType, e.budgetMin, e.budgetMax, e.requiredAreaMin, e.requiredAreaMax,
        e.expectedStart, e.expectedEnd, e.preferredRegion, e.ownerUserId,
        OpportunityStage.valueOf(e.stage), e.stageEnterAt, e.lostReasonCode, e.lostReason,
        e.version);
  }

  public static OpportunityStageHistory toDomain(OpportunityStageHistoryEntity e) {
    return new OpportunityStageHistory(e.id, e.tenantId, e.opportunityId, e.fromStage,
        e.toStage, e.changedBy, e.changedAt, e.durationSeconds, e.reason);
  }

  public static ViewingEntity toEntity(Viewing v) {
    ViewingEntity e = new ViewingEntity();
    e.id = v.id;
    e.tenantId = v.tenantId;
    e.viewingNo = v.viewingNo;
    e.customerId = v.customerId;
    e.opportunityId = v.opportunityId;
    e.appointmentTime = v.appointmentTime;
    e.advisorId = v.advisorId;
    e.status = v.status.name();
    e.arrivedAt = v.arrivedAt;
    e.completedAt = v.completedAt;
    e.customerFeedback = v.customerFeedback;
    e.intentionLevel = v.intentionLevel;
    e.advisorComment = v.advisorComment;
    e.nextFollowAt = v.nextFollowAt;
    return e;
  }

  public static Viewing toDomain(ViewingEntity e) {
    return Viewing.rehydrate(e.id, e.tenantId, e.viewingNo, e.customerId, e.opportunityId,
        e.appointmentTime, e.advisorId, ViewingStatus.valueOf(e.status), e.arrivedAt,
        e.completedAt, e.customerFeedback, e.intentionLevel, e.advisorComment, e.nextFollowAt);
  }

  public static QuotationEntity toEntity(Quotation q) {
    QuotationEntity e = new QuotationEntity();
    e.id = q.id;
    e.tenantId = q.tenantId;
    e.quotationNo = q.quotationNo;
    e.customerId = q.customerId;
    e.opportunityId = q.opportunityId;
    e.currentVersionNo = q.currentVersionNo;
    e.status = q.status.name();
    e.version = q.version;
    e.expectedVersion = q.persistedVersion;
    return e;
  }

  public static Quotation toDomain(
      QuotationEntity e, List<QuotationVersion> versions) {
    return Quotation.rehydrate(e.id, e.tenantId, e.quotationNo, e.customerId, e.opportunityId,
        e.currentVersionNo, QuotationStatus.valueOf(e.status), e.version, versions);
  }

  public static QuotationVersionEntity toEntity(QuotationVersion v) {
    QuotationVersionEntity e = new QuotationVersionEntity();
    e.id = v.id;
    e.tenantId = v.tenantId;
    e.quotationId = v.quotationId;
    e.versionNo = v.versionNo;
    e.currency = v.currency;
    e.validFrom = v.validFrom;
    e.validUntil = v.validUntil;
    e.subtotalAmount = v.subtotalAmount;
    e.discountAmount = v.discountAmount;
    e.totalAmount = v.totalAmount;
    e.depositAmount = v.depositAmount;
    e.billingCycleMonths = v.billingCycleMonths;
    e.status = v.status.name();
    e.approvalInstanceId = v.approvalInstanceId;
    e.createdBy = v.createdBy;
    e.createdAt = v.createdAt;
    return e;
  }

  public static QuotationVersion toDomain(
      QuotationVersionEntity e, List<QuotationItem> items) {
    return QuotationVersion.rehydrate(e.id, e.tenantId, e.quotationId, e.versionNo, e.currency,
        e.validFrom, e.validUntil, e.subtotalAmount, e.discountAmount, e.totalAmount,
        e.depositAmount, e.billingCycleMonths, QuotationStatus.valueOf(e.status),
        e.approvalInstanceId, e.createdBy, e.createdAt, items);
  }

  public static QuotationItemEntity toEntity(QuotationItem i) {
    QuotationItemEntity e = new QuotationItemEntity();
    e.id = i.id;
    e.tenantId = i.tenantId;
    e.quotationVersionId = i.quotationVersionId;
    e.resourceUnitId = i.resourceUnitId;
    e.offeringId = i.offeringId;
    e.startTime = i.startTime;
    e.endTime = i.endTime;
    e.quantity = i.quantity;
    e.unitPrice = i.unitPrice;
    e.guidancePrice = i.guidancePrice;
    e.floorPrice = i.floorPrice;
    e.discountAmount = i.discountAmount;
    e.finalAmount = i.finalAmount;
    return e;
  }

  public static QuotationItem toDomain(QuotationItemEntity e) {
    return QuotationItem.rehydrate(e.id, e.tenantId, e.quotationVersionId, e.resourceUnitId,
        e.offeringId, e.startTime, e.endTime, e.quantity, e.unitPrice, e.guidancePrice,
        e.floorPrice, e.discountAmount, e.finalAmount);
  }

  public static CrmActivityEntity toEntity(CrmActivity a) {
    CrmActivityEntity e = new CrmActivityEntity();
    e.id = a.id;
    e.tenantId = a.tenantId;
    e.customerId = a.customerId;
    e.opportunityId = a.opportunityId;
    e.activityType = a.activityType;
    e.content = a.content;
    e.operatorId = a.operatorId;
    e.occurredAt = a.occurredAt;
    e.nextFollowAt = a.nextFollowAt;
    return e;
  }

  public static CrmActivity toDomain(CrmActivityEntity e) {
    return CrmActivity.rehydrate(e.id, e.tenantId, e.customerId, e.opportunityId,
        e.activityType, e.content, e.operatorId, e.occurredAt, e.nextFollowAt);
  }

  public static CrmTaskEntity toEntity(CrmTask t) {
    CrmTaskEntity e = new CrmTaskEntity();
    e.id = t.id;
    e.tenantId = t.tenantId;
    e.taskNo = t.taskNo;
    e.customerId = t.customerId;
    e.opportunityId = t.opportunityId;
    e.taskType = t.taskType;
    e.title = t.title;
    e.dueAt = t.dueAt;
    e.ownerUserId = t.ownerUserId;
    e.status = t.status;
    return e;
  }

  public static CrmTask toDomain(CrmTaskEntity e) {
    CrmTask t = CrmTask.create(e.id, e.tenantId, e.taskNo, e.customerId, e.opportunityId,
        e.taskType, e.title, e.dueAt, e.ownerUserId);
    t.status = e.status;
    return t;
  }
}
