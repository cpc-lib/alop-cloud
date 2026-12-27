package cc.ivera.alop.agreement.infrastructure.persistence.mapper;

import cc.ivera.alop.agreement.infrastructure.persistence.entity.AgreementItemRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.AgreementPartyRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.AgreementRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.HandoverOrderRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.ResourceTransferRowEntity;
import java.math.BigDecimal;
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
}
