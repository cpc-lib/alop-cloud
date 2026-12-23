package com.company.alop.crm.application.command;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Write-side command contracts for CRM use cases. */
public final class CrmCommands {

  private CrmCommands() {}

  public record CreateLeadCommand(
      long tenantId, String leadNo, String source, String name, String phoneCiphertext,
      String phoneHash, String email, String company, String requirement,
      Long ownerUserId, Long ownerTeamId) {}

  public record LeadActionCommand(long tenantId, long leadId, String action) {}

  public record CreateCustomerCommand(
      long tenantId, String customerNo, String customerType, String customerName,
      String phoneCiphertext, String phoneHash, String email, String companyName, String source,
      Long ownerUserId, Long ownerTeamId) {}

  public record CustomerActionCommand(
      long tenantId, long customerId, String action, Long newOwnerId, Long newOwnerTeamId,
      String reason, Long operatorId) {}

  public record MergeCustomerCommand(
      long tenantId, long sourceCustomerId, long targetCustomerId, long operatorId) {}

  public record CreateOpportunityCommand(
      long tenantId, String opportunityNo, long customerId, String opportunityType,
      BigDecimal budgetMin, BigDecimal budgetMax, Instant expectedStart, Instant expectedEnd,
      String preferredRegion, Long ownerUserId) {}

  public record OpportunityStageCommand(
      long tenantId, long opportunityId, String targetStage, String lostReasonCode,
      String lostReason, Long operatorId) {}

  public record CreateViewingCommand(
      long tenantId, String viewingNo, long customerId, Long opportunityId,
      Instant appointmentTime, long advisorId) {}

  public record ViewingActionCommand(
      long tenantId, long viewingId, String action, Instant appointmentTime,
      String customerFeedback, String intentionLevel, String advisorComment, Instant nextFollowAt) {}

  public record QuotationItemCommand(
      long id, long resourceUnitId, long offeringId, Instant startTime, Instant endTime,
      BigDecimal quantity, BigDecimal unitPrice, BigDecimal guidancePrice, BigDecimal floorPrice,
      BigDecimal discountAmount) {}

  public record CreateQuotationCommand(
      long tenantId, String quotationNo, long customerId, long opportunityId, long versionId,
      String currency, Instant validFrom, Instant validUntil, BigDecimal depositAmount,
      Integer billingCycleMonths, long createdBy, List<QuotationItemCommand> items,
      boolean specialApproval) {}

  public record AddQuotationVersionCommand(
      long tenantId, long quotationId, long versionId, String currency, Instant validFrom,
      Instant validUntil, BigDecimal depositAmount, Integer billingCycleMonths, long createdBy,
      List<QuotationItemCommand> items, boolean specialApproval) {}

  public record QuotationActionCommand(
      long tenantId, long quotationId, int versionNo, String action, String approvalInstanceId) {}

  public record RecordActivityCommand(
      long tenantId, long customerId, Long opportunityId, String activityType, String content,
      long operatorId, Instant nextFollowAt) {}

  public record CreateTaskCommand(
      long tenantId, String taskNo, Long customerId, Long opportunityId, String taskType,
      String title, Instant dueAt, long ownerUserId) {}

  public record TaskActionCommand(long tenantId, long taskId, String action) {}
}
