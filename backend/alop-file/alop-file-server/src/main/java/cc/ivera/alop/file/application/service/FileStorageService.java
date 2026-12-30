package cc.ivera.alop.file.application.service;

import cc.ivera.alop.file.infrastructure.persistence.entity.FileObjectRowEntity;
import cc.ivera.alop.file.infrastructure.persistence.entity.FileQuotaRowEntity;
import cc.ivera.alop.file.infrastructure.persistence.mapper.FileStorageMapper;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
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
        FileQuotaRowEntity quota = mapper.findQuota(tenantId);
        if (quota != null) {
          long maxBytes = quota.getMaxStorageBytes();
          long usedBytes = quota.getUsedStorageBytes();
          int version = quota.getVersion() == null ? 0 : quota.getVersion();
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
    String cleanType = businessType.trim();
    String cleanTag = (tag != null && !tag.isBlank()) ? tag.trim() : "ATTACHMENT";
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      try {
        session.getMapper(FileStorageMapper.class).insertBinding(
            id, tenantId, fileId, cleanType, businessId, cleanTag, userId, toUtc(clock.instant()));
      } catch (RuntimeException dupEx) {
        if (isDuplicateKey(dupEx)) {
          for (FileBindingRecord existing : listBindings(tenantId, cleanType, businessId)) {
            if (existing.fileId() == fileId && cleanTag.equals(existing.tag())) {
              return existing;
            }
          }
        }
        throw dupEx;
      }
    }
    return new FileBindingRecord(id, tenantId, fileId, cleanType, businessId, cleanTag, userId);
  }

  private static boolean isDuplicateKey(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        int code = sqlEx.getErrorCode();
        if ("23000".equals(state) || "23505".equals(state) || code == 1062 || code == 23505) {
          return true;
        }
      }
      String msg = cur.getMessage();
      if (msg != null && (msg.contains("Duplicate entry") || msg.contains("Unique index")
          || msg.contains("UNIQUE constraint") || msg.contains("23505"))) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }

  public List<FileBindingRecord> listBindings(long tenantId, String businessType, long businessId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(FileStorageMapper.class).listBindings(tenantId, businessType, businessId).stream()
          .map(r -> new FileBindingRecord(
              r.getId(),
              r.getTenantId(),
              r.getFileId(),
              r.getBusinessType(),
              r.getBusinessId(),
              r.getTag(),
              r.getBoundBy()))
          .toList();
    }
  }

  public FileObjectRecord findFileForTenant(long tenantId, long fileId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return mapFile(session.getMapper(FileStorageMapper.class).findFile(tenantId, fileId));
    }
  }

  private static FileObjectRecord mapFile(FileObjectRowEntity r) {
    if (r == null) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    return new FileObjectRecord(
        r.getId(),
        r.getTenantId(),
        r.getObjectKey(),
        r.getBucket(),
        r.getOriginalName(),
        r.getContentType(),
        r.getSizeBytes(),
        r.getSha256(),
        r.getVirusScanStatus(),
        r.getStatus(),
        r.getVersion() == null ? 0 : r.getVersion());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
