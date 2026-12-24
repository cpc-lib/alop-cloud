package com.company.alop.asset.infrastructure.persistence.mapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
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

  List<Map<String, Object>> listCertificates(
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("resourceUnitId") Long resourceUnitId);

  List<Map<String, Object>> listExpiringCertificates(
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

  List<Map<String, Object>> listOwnershipUnits(
      @Param("tenantId") long tenantId,
      @Param("assetId") long assetId,
      @Param("resourceUnitId") Long resourceUnitId);

  int deactivateOwnershipUnit(
      @Param("tenantId") long tenantId,
      @Param("ownershipId") long ownershipId,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);
}
