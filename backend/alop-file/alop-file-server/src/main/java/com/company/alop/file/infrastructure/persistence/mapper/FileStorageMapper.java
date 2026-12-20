package com.company.alop.file.infrastructure.persistence.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for file objects, bindings, and tenant storage quota. */
public interface FileStorageMapper {

  Map<String, Object> findQuota(@Param("tenantId") long tenantId);

  int consumeQuotaCas(
      @Param("tenantId") long tenantId,
      @Param("sizeBytes") long sizeBytes,
      @Param("version") int version);

  int insertFileObject(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("objectKey") String objectKey,
      @Param("bucket") String bucket,
      @Param("originalName") String originalName,
      @Param("contentType") String contentType,
      @Param("sizeBytes") long sizeBytes,
      @Param("sha256") String sha256,
      @Param("uploadedBy") long uploadedBy,
      @Param("now") LocalDateTime now);

  int completeFileCas(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("scanResult") String scanResult,
      @Param("status") String status,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  Map<String, Object> findFile(@Param("tenantId") long tenantId, @Param("fileId") long fileId);

  int insertBinding(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("fileId") long fileId,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId,
      @Param("tag") String tag,
      @Param("boundBy") long boundBy,
      @Param("now") LocalDateTime now);

  List<Map<String, Object>> listBindings(
      @Param("tenantId") long tenantId,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId);
}
