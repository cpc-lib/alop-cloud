package com.company.alop.agreement.infrastructure.persistence.mapper;

import com.company.alop.agreement.infrastructure.persistence.entity.AgreementChangeEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementItemEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementPartyEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementSignSagaEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementSnapshotEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.HandoverItemEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.HandoverOrderEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.RenewalPriorityEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.ResourceTransferEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.ResourceTransferSagaEntity;
import com.company.alop.agreement.infrastructure.persistence.entity.SignatureProcessEntity;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** XML-backed mapper for the full agreement domain persistence model. */
@Mapper
public interface AgreementDomainMapper {

  int insertAgreement(AgreementEntity entity);
  int updateAgreement(@Param("e") AgreementEntity entity, @Param("expectedVersion") int expectedVersion);
  AgreementEntity findAgreementById(@Param("tenantId") long tenantId, @Param("id") long id);
  AgreementEntity findAgreementByNo(@Param("tenantId") long tenantId, @Param("agreementNo") String agreementNo);
  List<AgreementEntity> listAgreementsByTenant(@Param("tenantId") long tenantId);
  List<AgreementEntity> listAgreementsByCustomer(@Param("tenantId") long tenantId, @Param("customerId") long customerId);

  int insertAgreementItem(AgreementItemEntity entity);
  int updateAgreementItem(@Param("e") AgreementItemEntity entity);
  AgreementItemEntity findAgreementItem(@Param("tenantId") long tenantId, @Param("id") long id);
  List<AgreementItemEntity> listAgreementItems(@Param("tenantId") long tenantId, @Param("agreementId") long agreementId);

  int insertAgreementParty(AgreementPartyEntity entity);
  int updateAgreementParty(@Param("e") AgreementPartyEntity entity, @Param("expectedVersion") int expectedVersion);
  AgreementPartyEntity findAgreementParty(@Param("tenantId") long tenantId, @Param("id") long id);
  List<AgreementPartyEntity> listAgreementParties(
      @Param("tenantId") long tenantId, @Param("agreementId") long agreementId,
      @Param("includeRemoved") boolean includeRemoved);

  int insertAgreementChange(AgreementChangeEntity entity);
  int updateAgreementChange(@Param("e") AgreementChangeEntity entity);
  AgreementChangeEntity findAgreementChange(@Param("tenantId") long tenantId, @Param("id") long id);
  List<AgreementChangeEntity> listAgreementChanges(
      @Param("tenantId") long tenantId, @Param("agreementId") long agreementId);

  int insertAgreementSnapshot(AgreementSnapshotEntity entity);
  List<AgreementSnapshotEntity> listAgreementSnapshots(
      @Param("tenantId") long tenantId, @Param("agreementId") long agreementId);
  AgreementSnapshotEntity findLatestAgreementSnapshot(
      @Param("tenantId") long tenantId, @Param("agreementId") long agreementId,
      @Param("snapshotType") String snapshotType);

  int insertSignatureProcess(SignatureProcessEntity entity);
  int updateSignatureProcess(SignatureProcessEntity entity);
  SignatureProcessEntity findSignatureProcessByAgreement(
      @Param("tenantId") long tenantId, @Param("agreementId") long agreementId);

  int insertHandoverOrder(HandoverOrderEntity entity);
  int updateHandoverOrder(HandoverOrderEntity entity);
  HandoverOrderEntity findHandoverOrder(@Param("tenantId") long tenantId, @Param("id") long id);
  List<HandoverOrderEntity> listHandoverOrders(
      @Param("tenantId") long tenantId, @Param("agreementId") long agreementId);
  int insertHandoverItem(HandoverItemEntity entity);
  List<HandoverItemEntity> listHandoverItems(
      @Param("tenantId") long tenantId, @Param("handoverOrderId") long handoverOrderId);

  int insertRenewalPriority(RenewalPriorityEntity entity);
  int updateRenewalPriority(RenewalPriorityEntity entity);
  RenewalPriorityEntity findRenewalPriority(@Param("tenantId") long tenantId, @Param("id") long id);
  List<RenewalPriorityEntity> listRenewalPriorities(
      @Param("tenantId") long tenantId, @Param("agreementId") long agreementId);

  int insertResourceTransfer(ResourceTransferEntity entity);
  int updateResourceTransfer(@Param("e") ResourceTransferEntity entity, @Param("expectedVersion") int expectedVersion);
  ResourceTransferEntity findResourceTransfer(@Param("tenantId") long tenantId, @Param("id") long id);
  List<ResourceTransferEntity> listResourceTransfers(
      @Param("tenantId") long tenantId, @Param("agreementId") long agreementId);

  int insertSignSaga(AgreementSignSagaEntity entity);
  int updateSignSaga(AgreementSignSagaEntity entity);
  AgreementSignSagaEntity findSignSagaByRequestId(
      @Param("tenantId") long tenantId, @Param("requestId") String requestId);
  AgreementSignSagaEntity findSignSagaByAgreementId(
      @Param("tenantId") long tenantId, @Param("agreementId") long agreementId);

  int insertTransferSaga(ResourceTransferSagaEntity entity);
  int updateTransferSaga(ResourceTransferSagaEntity entity);
  ResourceTransferSagaEntity findTransferSagaByTransferId(
      @Param("tenantId") long tenantId, @Param("transferId") long transferId);
}
