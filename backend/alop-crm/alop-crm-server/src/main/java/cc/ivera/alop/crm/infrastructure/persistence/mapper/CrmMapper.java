package cc.ivera.alop.crm.infrastructure.persistence.mapper;

import cc.ivera.alop.crm.infrastructure.persistence.entity.AppQuotationRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.CustomerRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.LeadRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.OpportunityRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.ViewingAppointmentRowEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for CRM leads, customers, ownership history, opportunities, quotations, and viewings. */
public interface CrmMapper {

  int insertLead(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("leadNo") String leadNo,
      @Param("source") String source,
      @Param("name") String name,
      @Param("ownerUserId") Long ownerUserId,
      @Param("now") LocalDateTime now);

  LeadRowEntity findLead(
      @Param("tenantId") long tenantId,
      @Param("leadId") long leadId);

  List<LeadRowEntity> listLeads(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("limit") int limit);

  int convertLeadCas(
      @Param("tenantId") long tenantId,
      @Param("leadId") long leadId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertCustomer(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("customerNo") String customerNo,
      @Param("customerType") String customerType,
      @Param("customerName") String customerName,
      @Param("ownerUserId") Long ownerUserId,
      @Param("now") LocalDateTime now);

  CustomerRowEntity findCustomerScoped(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId,
      @Param("scopeMode") String scopeMode,
      @Param("scopeUserId") Long scopeUserId,
      @Param("allowedTeamIds") Collection<Long> allowedTeamIds);

  int transferCustomerOwnershipCas(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId,
      @Param("expectedVersion") int expectedVersion,
      @Param("newOwnerId") long newOwnerId,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertCustomerOwnershipHistory(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId,
      @Param("oldOwnerId") Long oldOwnerId,
      @Param("newOwnerId") long newOwnerId,
      @Param("reason") String reason,
      @Param("changedBy") long changedBy,
      @Param("changedAt") LocalDateTime changedAt);

  int insertOpportunity(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("opportunityNo") String opportunityNo,
      @Param("customerId") long customerId,
      @Param("opportunityType") String opportunityType,
      @Param("expectedStart") LocalDateTime expectedStart,
      @Param("expectedEnd") LocalDateTime expectedEnd,
      @Param("ownerUserId") Long ownerUserId,
      @Param("stageEnterAt") LocalDateTime stageEnterAt);

  OpportunityRowEntity findOpportunity(
      @Param("tenantId") long tenantId,
      @Param("opportunityId") long opportunityId);

  List<OpportunityRowEntity> listOpportunities(
      @Param("tenantId") long tenantId,
      @Param("customerId") Long customerId,
      @Param("stage") String stage,
      @Param("limit") int limit);

  int advanceOpportunityStageCas(
      @Param("tenantId") long tenantId,
      @Param("opportunityId") long opportunityId,
      @Param("expectedVersion") int expectedVersion,
      @Param("fromStage") String fromStage,
      @Param("toStage") String toStage,
      @Param("stageEnterAt") LocalDateTime stageEnterAt,
      @Param("lostReasonCode") String lostReasonCode,
      @Param("lostReason") String lostReason);

  int insertOpportunityStageHistory(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("opportunityId") long opportunityId,
      @Param("fromStage") String fromStage,
      @Param("toStage") String toStage,
      @Param("changedBy") long changedBy,
      @Param("changedAt") LocalDateTime changedAt,
      @Param("reason") String reason);

  int insertQuotation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("quotationNo") String quotationNo,
      @Param("customerId") long customerId,
      @Param("opportunityId") long opportunityId);

  int insertQuotationVersion(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("quotationId") long quotationId,
      @Param("currency") String currency,
      @Param("validFrom") LocalDateTime validFrom,
      @Param("validUntil") LocalDateTime validUntil,
      @Param("subtotalAmount") BigDecimal subtotalAmount,
      @Param("discountAmount") BigDecimal discountAmount,
      @Param("totalAmount") BigDecimal totalAmount,
      @Param("depositAmount") BigDecimal depositAmount,
      @Param("billingCycleMonths") Integer billingCycleMonths,
      @Param("createdBy") long createdBy,
      @Param("createdAt") LocalDateTime createdAt);

  int insertQuotationItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("quotationVersionId") long quotationVersionId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("offeringId") long offeringId,
      @Param("startTime") LocalDateTime startTime,
      @Param("endTime") LocalDateTime endTime,
      @Param("quantity") BigDecimal quantity,
      @Param("unitPrice") BigDecimal unitPrice,
      @Param("discountAmount") BigDecimal discountAmount,
      @Param("finalAmount") BigDecimal finalAmount);

  Integer findQuotationVersion(@Param("tenantId") long tenantId, @Param("quotationId") long quotationId);

  int updateQuotationVersionStatus(
      @Param("tenantId") long tenantId,
      @Param("quotationId") long quotationId,
      @Param("versionNo") int versionNo,
      @Param("targetStatus") String targetStatus,
      @Param("allowedFrom") Collection<String> allowedFrom);

  int updateQuotationStatusCas(
      @Param("tenantId") long tenantId,
      @Param("quotationId") long quotationId,
      @Param("targetStatus") String targetStatus,
      @Param("expectedVersion") int expectedVersion);

  int insertViewing(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("viewingNo") String viewingNo,
      @Param("customerId") long customerId,
      @Param("opportunityId") Long opportunityId,
      @Param("appointmentTime") LocalDateTime appointmentTime,
      @Param("advisorId") long advisorId,
      @Param("intentionLevel") String intentionLevel);

  int insertViewingResource(
      @Param("tenantId") long tenantId,
      @Param("viewingId") long viewingId,
      @Param("resourceUnitId") long resourceUnitId);

  List<ViewingAppointmentRowEntity> listMyViewings(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId);

  AppQuotationRowEntity findAppQuotation(
      @Param("tenantId") long tenantId,
      @Param("quotationId") long quotationId,
      @Param("customerId") long customerId);

  ViewingAppointmentRowEntity findViewing(
      @Param("tenantId") long tenantId,
      @Param("viewingId") long viewingId);

  int completeViewingCas(
      @Param("tenantId") long tenantId,
      @Param("viewingId") long viewingId,
      @Param("completedAt") LocalDateTime completedAt,
      @Param("customerFeedback") String customerFeedback,
      @Param("intentionLevel") String intentionLevel,
      @Param("advisorComment") String advisorComment);
}
