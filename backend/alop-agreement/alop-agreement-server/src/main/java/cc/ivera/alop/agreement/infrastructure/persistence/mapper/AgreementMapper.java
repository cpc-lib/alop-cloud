package cc.ivera.alop.agreement.infrastructure.persistence.mapper;

import cc.ivera.alop.agreement.infrastructure.persistence.entity.AgreementItemRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.AgreementPartyRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.AgreementRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.HandoverItemRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.HandoverOrderRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.PrelistingRecordRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.RenewalBiddingEntryRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.RenewalPriorityRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.ResourceTransferRowEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AgreementMapper {

  int insertAgreement(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementNo") String agreementNo,
      @Param("agreementType") String agreementType,
      @Param("customerId") long customerId,
      @Param("sourceQuotationVersionId") long sourceQuotationVersionId,
      @Param("sourceReservationId") long sourceReservationId,
      @Param("startTime") LocalDateTime startTime,
      @Param("endTime") LocalDateTime endTime,
      @Param("currency") String currency,
      @Param("totalAmount") BigDecimal totalAmount,
      @Param("depositAmount") BigDecimal depositAmount,
      @Param("now") LocalDateTime now);

  AgreementRowEntity findAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  AgreementRowEntity findAgreementByNo(
      @Param("tenantId") long tenantId,
      @Param("agreementNo") String agreementNo);

  int linkPreviousAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("previousAgreementId") long previousAgreementId);

  int insertRenewalAgreementItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("offeringId") long offeringId,
      @Param("startTime") LocalDateTime startTime,
      @Param("endTime") LocalDateTime endTime,
      @Param("unitPrice") BigDecimal unitPrice,
      @Param("quantity") BigDecimal quantity,
      @Param("amount") BigDecimal amount);

  AgreementRowEntity findAgreementForSignedOutbox(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  List<AgreementItemRowEntity> listAgreementItemsForOutbox(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  AgreementRowEntity findAgreementForClosedOutbox(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  Long findAgreementCustomerId(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  int signAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int insertSignProcess(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("reservationId") long reservationId,
      @Param("requestId") String requestId,
      @Param("now") LocalDateTime now);

  int transitionAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("expectedStatus") String expectedStatus,
      @Param("targetStatus") String targetStatus,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int requestAgreementTermination(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  List<AgreementRowEntity> listAgreements(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("limit") int limit);

  List<AgreementRowEntity> listMyAgreements(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId);

  HandoverOrderRowEntity findMyHandover(
      @Param("tenantId") long tenantId,
      @Param("handoverId") long handoverId,
      @Param("customerId") long customerId);

  List<AgreementPartyRowEntity> listParties(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("includeAllHistory") boolean includeAllHistory,
      @Param("scopeType") String scopeType,
      @Param("actorUserId") Long actorUserId);

  AgreementPartyRowEntity findParty(
      @Param("tenantId") long tenantId,
      @Param("partyId") long partyId);

  int insertParty(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("partyRole") String partyRole,
      @Param("partyType") String partyType,
      @Param("customerId") Long customerId,
      @Param("organizationId") Long organizationId,
      @Param("legalNameSnapshot") String legalNameSnapshot,
      @Param("taxNoSnapshot") String taxNoSnapshot,
      @Param("contactNameSnapshot") String contactNameSnapshot,
      @Param("emailMaskedSnapshot") String emailMaskedSnapshot,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  int removeParty(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("partyId") long partyId,
      @Param("expectedVersion") int expectedVersion,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  List<ResourceTransferRowEntity> listResourceTransfers(
      @Param("tenantId") long tenantId,
      @Param("agreementId") Long agreementId,
      @Param("status") String status,
      @Param("scopeType") String scopeType,
      @Param("actorUserId") Long actorUserId);

  ResourceTransferRowEntity findResourceTransfer(
      @Param("tenantId") long tenantId,
      @Param("transferId") long transferId);

  int insertResourceTransfer(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("transferNo") String transferNo,
      @Param("agreementId") long agreementId,
      @Param("customerId") long customerId,
      @Param("fromResourceUnitId") long fromResourceUnitId,
      @Param("toResourceUnitId") long toResourceUnitId,
      @Param("requestedEffectiveAt") LocalDateTime requestedEffectiveAt,
      @Param("reasonType") String reasonType,
      @Param("reason") String reason,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  int submitResourceTransfer(
      @Param("tenantId") long tenantId,
      @Param("transferId") long transferId,
      @Param("reason") String reason,
      @Param("expectedVersion") int expectedVersion,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  int insertParkingVehicleBinding(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("agreementItemId") long agreementItemId,
      @Param("parkingResourceId") long parkingResourceId,
      @Param("vehicleId") long vehicleId,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  long countOutboxByStatus(@Param("status") String status);

  long countUnknownFilings();

  long countUnknownMortgages();

  long countActiveAgreements(@Param("tenantId") long tenantId);

  long countOpenAgreementChanges(@Param("tenantId") long tenantId);

  long countOpenHandovers(@Param("tenantId") long tenantId);

  long countOpenSaleSubscriptions(@Param("tenantId") long tenantId);

  long countOpenSaleContracts(@Param("tenantId") long tenantId);

  long countUnknownSaleFilings(@Param("tenantId") long tenantId);

  long countOpenSaleCancellations(@Param("tenantId") long tenantId);

  Long findFirstAgreementResourceUnitId(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  List<HandoverOrderRowEntity> listHandoversByAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  HandoverOrderRowEntity findHandoverOrderById(
      @Param("tenantId") long tenantId,
      @Param("handoverOrderId") long handoverOrderId);

  int insertMoveOutHandover(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("handoverNo") String handoverNo,
      @Param("agreementId") long agreementId,
      @Param("plannedAt") LocalDateTime plannedAt);

  int confirmHandoverCas(
      @Param("tenantId") long tenantId,
      @Param("handoverId") long handoverId,
      @Param("completedAt") LocalDateTime completedAt,
      @Param("signedFileId") Long signedFileId);

  List<HandoverItemRowEntity> listHandoverItemsByOrder(
      @Param("tenantId") long tenantId,
      @Param("handoverOrderId") long handoverOrderId);

  int insertHandoverItemRow(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("handoverOrderId") long handoverOrderId,
      @Param("itemType") String itemType,
      @Param("itemName") String itemName,
      @Param("beforeValue") String beforeValue,
      @Param("afterValue") String afterValue,
      @Param("amount") BigDecimal amount,
      @Param("evidenceFileId") Long evidenceFileId);

  RenewalPriorityRowEntity findLatestRenewalPriority(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  int insertRenewalPriorityRow(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("customerId") long customerId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("priorityStart") LocalDateTime priorityStart,
      @Param("priorityEnd") LocalDateTime priorityEnd,
      @Param("priorityMode") String priorityMode,
      @Param("status") String status);

  int updateRenewalPriorityDecision(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedStatus") String expectedStatus,
      @Param("targetStatus") String targetStatus,
      @Param("decisionAt") LocalDateTime decisionAt,
      @Param("decisionBy") long decisionBy,
      @Param("decisionReason") String decisionReason);

  PrelistingRecordRowEntity findPrelistingByAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  int insertPrelistingRecord(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("renewalPriorityId") Long renewalPriorityId,
      @Param("resourceUnitId") long resourceUnitId,
      @Param("listingNo") String listingNo,
      @Param("askingMonthlyRent") BigDecimal askingMonthlyRent,
      @Param("currency") String currency,
      @Param("availableFromDate") LocalDate availableFromDate,
      @Param("earliestPrelistDate") LocalDate earliestPrelistDate,
      @Param("incumbentCanBid") int incumbentCanBid,
      @Param("publishedBy") long publishedBy,
      @Param("publishedAt") LocalDateTime publishedAt,
      @Param("remark") String remark);

  int awardPrelistingRecord(
      @Param("tenantId") long tenantId,
      @Param("prelistingId") long prelistingId,
      @Param("winningBidId") long winningBidId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int cancelPrelistingRecord(
      @Param("tenantId") long tenantId,
      @Param("prelistingId") long prelistingId,
      @Param("expectedVersion") int expectedVersion,
      @Param("remark") String remark,
      @Param("now") LocalDateTime now);

  int markAllOpenBidsWithdrawn(
      @Param("tenantId") long tenantId,
      @Param("prelistingId") long prelistingId,
      @Param("now") LocalDateTime now);

  List<RenewalBiddingEntryRowEntity> listBidsByPrelisting(
      @Param("tenantId") long tenantId,
      @Param("prelistingId") long prelistingId);

  RenewalBiddingEntryRowEntity findBidById(
      @Param("tenantId") long tenantId,
      @Param("bidId") long bidId);

  int insertRenewalBid(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("prelistingId") long prelistingId,
      @Param("agreementId") long agreementId,
      @Param("bidderType") String bidderType,
      @Param("bidderCustomerId") long bidderCustomerId,
      @Param("bidderName") String bidderName,
      @Param("bidMonthlyRent") BigDecimal bidMonthlyRent,
      @Param("proposedTermMonths") int proposedTermMonths,
      @Param("currency") String currency,
      @Param("remark") String remark,
      @Param("now") LocalDateTime now);

  int markBidAwarded(
      @Param("tenantId") long tenantId,
      @Param("bidId") long bidId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int markCompetingBidsOutbid(
      @Param("tenantId") long tenantId,
      @Param("prelistingId") long prelistingId,
      @Param("winningBidId") long winningBidId,
      @Param("now") LocalDateTime now);
}
