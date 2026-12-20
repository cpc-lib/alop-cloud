package com.company.alop.file.application.service;

import com.company.alop.file.infrastructure.persistence.mapper.FileStorageMapper;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free (optimistic CAS) MyBatis-Plus + XML service for tenant-scoped file uploads,
 * virus scan state transitions, storage quota reservation, and business entity file bindings.
 */
public class FileStorageService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public record FileObjectRecord(
      long id, long tenantId, String objectKey, String bucket, String originalName,
      String contentType, long sizeBytes, String sha256, String virusScanStatus, String status, int version) {}

  public record FileBindingRecord(
      long id, long tenantId, long fileId, String businessType, long businessId, String tag, long boundBy) {}

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(21);

  public FileStorageService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public FileStorageService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(FileStorageMapper.class),
        List.of("mapper/FileStorageMapper.xml")), idGenerator, clock);
  }

  public FileStorageService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public FileObjectRecord initiateUpload(
      long tenantId, long userId, String bucket, String originalName,
      String contentType, long sizeBytes, String sha256) throws SQLException {
    if (tenantId <= 0 || userId <= 0 || originalName == null || originalName.isBlank() || sizeBytes <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    String safeBucket = (bucket != null && !bucket.isBlank()) ? bucket.trim() : "alop-default";
    String safeName = originalName.trim().replaceAll("[^a-zA-Z0-9._-]", "_");
    long id = idGenerator.getAsLong();
    String objectKey = "t-" + tenantId + "/uploads/" + id + "/" + safeName;
    String safeContentType = contentType != null ? contentType.trim() : "application/octet-stream";
    String safeSha = sha256 != null ? sha256.trim() : "";
    LocalDateTime now = toUtc(clock.instant());

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      FileStorageMapper mapper = session.getMapper(FileStorageMapper.class);
      try {
        Map<String, Object> quota = mapper.findQuota(tenantId);
        if (quota != null) {
          long maxBytes = ((Number) col(quota, "max_storage_bytes")).longValue();
          long usedBytes = ((Number) col(quota, "used_storage_bytes")).longValue();
          int version = ((Number) col(quota, "version")).intValue();
          if (usedBytes + sizeBytes > maxBytes) {
            throw new BusinessException(CommonErrors.TENANT_QUOTA_EXCEEDED);
          }
          if (mapper.consumeQuotaCas(tenantId, sizeBytes, version) != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        mapper.insertFileObject(
            id, tenantId, objectKey, safeBucket, originalName.trim(),
            safeContentType, sizeBytes, safeSha, userId, now);
        session.commit();
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    }
    return new FileObjectRecord(id, tenantId, objectKey, safeBucket, originalName.trim(),
        contentType, sizeBytes, sha256, "PENDING", "PENDING", 0);
  }

  public FileObjectRecord completeUpload(long tenantId, long fileId, String scanResult, int expectedVersion)
      throws SQLException {
    String normalizedScan = "INFECTED".equalsIgnoreCase(scanResult) ? "INFECTED" : "CLEAN";
    String targetStatus = "INFECTED".equals(normalizedScan) ? "QUARANTINED" : "AVAILABLE";
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FileStorageMapper mapper = session.getMapper(FileStorageMapper.class);
      if (mapper.completeFileCas(fileId, tenantId, normalizedScan, targetStatus, expectedVersion, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return mapFile(mapper.findFile(tenantId, fileId));
    }
  }

  public FileBindingRecord bindFile(
      long tenantId, long userId, long fileId, String businessType, long businessId, String tag) throws SQLException {
    if (businessType == null || businessType.isBlank() || businessId <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    FileObjectRecord file = findFileForTenant(tenantId, fileId);
    if (!"AVAILABLE".equals(file.status())) {
      throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
    }
    long id = idGenerator.getAsLong();
    String cleanTag = (tag != null && !tag.isBlank()) ? tag.trim() : "ATTACHMENT";
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(FileStorageMapper.class).insertBinding(
          id, tenantId, fileId, businessType.trim(), businessId, cleanTag, userId, toUtc(clock.instant()));
    }
    return new FileBindingRecord(id, tenantId, fileId, businessType.trim(), businessId, cleanTag, userId);
  }

  public List<FileBindingRecord> listBindings(long tenantId, String businessType, long businessId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(FileStorageMapper.class).listBindings(tenantId, businessType, businessId).stream()
          .map(r -> new FileBindingRecord(
              ((Number) col(r, "id")).longValue(),
              ((Number) col(r, "tenant_id")).longValue(),
              ((Number) col(r, "file_id")).longValue(),
              (String) col(r, "business_type"),
              ((Number) col(r, "business_id")).longValue(),
              (String) col(r, "tag"),
              ((Number) col(r, "bound_by")).longValue()))
          .toList();
    }
  }

  public FileObjectRecord findFileForTenant(long tenantId, long fileId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return mapFile(session.getMapper(FileStorageMapper.class).findFile(tenantId, fileId));
    }
  }

  private static FileObjectRecord mapFile(Map<String, Object> r) {
    if (r == null) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    return new FileObjectRecord(
        ((Number) col(r, "id")).longValue(),
        ((Number) col(r, "tenant_id")).longValue(),
        (String) col(r, "object_key"),
        (String) col(r, "bucket"),
        (String) col(r, "original_name"),
        (String) col(r, "content_type"),
        ((Number) col(r, "size_bytes")).longValue(),
        (String) col(r, "sha256"),
        (String) col(r, "virus_scan_status"),
        (String) col(r, "status"),
        ((Number) col(r, "version")).intValue());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
