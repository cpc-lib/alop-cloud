package cc.ivera.alop.asset.infrastructure.persistence.mapper;

import cc.ivera.alop.asset.infrastructure.persistence.entity.AssetCertificateEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.AssetOwnershipUnitEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AssetGovernanceMapper {

  int insertCertificate(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("resourceUnitId") Long resourceUnitId,
      @Param("certType") String certType,
      @Param("certNo") String certNo,
      @Param("ownerUnitName") String ownerUnitName,
      @Param("issuingAuthority") String issuingAuthority,
      @Param("certArea") BigDecimal certArea,
      @Param("usageType") String usageType,
      @Param("issuedDate") LocalDate issuedDate,
      @Param("expireDate") LocalDate expireDate,
      @Param("encumbranceStatus") String encumbranceStatus,
      @Param("status") String status,
      @Param("fileId") Long fileId,
      @Param("remark") String remark,
      @Param("now") LocalDateTime now);

  List<AssetCertificateEntity> listCertificates(
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("resourceUnitId") Long resourceUnitId);

  List<AssetCertificateEntity> listExpiringCertificates(
      @Param("tenantId") long tenantId,
      @Param("deadlineDate") LocalDate deadlineDate);

  int updateCertificateEncumbrance(
      @Param("tenantId") long tenantId,
      @Param("certId") long certId,
      @Param("encumbranceStatus") String encumbranceStatus,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int archiveCertificate(
      @Param("tenantId") long tenantId,
      @Param("certId") long certId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  int countSealedCertificates(
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("resourceUnitId") Long resourceUnitId);

  int insertOwnershipUnit(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("resourceUnitId") Long resourceUnitId,
      @Param("ownerRefType") String ownerRefType,
      @Param("ownerRefId") Long ownerRefId,
      @Param("ownerUnitName") String ownerUnitName,
      @Param("ownerCreditCode") String ownerCreditCode,
      @Param("ownershipRatio") BigDecimal ownershipRatio,
      @Param("isPrimary") int isPrimary,
      @Param("effectiveFrom") LocalDate effectiveFrom,
      @Param("effectiveTo") LocalDate effectiveTo,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  List<AssetOwnershipUnitEntity> listOwnershipUnits(
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("resourceUnitId") Long resourceUnitId);

  int deactivateOwnershipUnit(
      @Param("tenantId") long tenantId,
      @Param("ownershipId") long ownershipId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  Integer findAssetVersion(
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId);

  int bumpAssetVersionCas(
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);
}
