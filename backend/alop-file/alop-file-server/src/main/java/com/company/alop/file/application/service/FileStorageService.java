package com.company.alop.file.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free (optimistic CAS) service for tenant-scoped file uploads, virus scan state transitions,
 * storage quota reservation, and business entity file bindings.
 */
public class FileStorageService {

  private final DataSource dataSource;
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
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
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
    Instant now = clock.instant();

    try (Connection conn = dataSource.getConnection()) {
      conn.setAutoCommit(false);
      try {
        reserveStorageQuotaIfPresent(conn, tenantId, sizeBytes);
        String sql = "INSERT INTO file_object (id, tenant_id, object_key, bucket, original_name, content_type, "
            + "size_bytes, sha256, virus_scan_status, status, uploaded_by, version, created_at, updated_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', 'PENDING', ?, 0, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
          ps.setLong(1, id);
          ps.setLong(2, tenantId);
          ps.setString(3, objectKey);
          ps.setString(4, safeBucket);
          ps.setString(5, originalName.trim());
          ps.setString(6, contentType != null ? contentType.trim() : "application/octet-stream");
          ps.setLong(7, sizeBytes);
          ps.setString(8, sha256 != null ? sha256.trim() : "");
          ps.setLong(9, userId);
          ps.setTimestamp(10, Timestamp.from(now));
          ps.setTimestamp(11, Timestamp.from(now));
          ps.executeUpdate();
        }
        conn.commit();
      } catch (SQLException | RuntimeException ex) {
        conn.rollback();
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
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE file_object SET virus_scan_status=?, status=?, version=version+1, updated_at=? "
                 + "WHERE id=? AND tenant_id=? AND status='PENDING' AND version=?")) {
      ps.setString(1, normalizedScan);
      ps.setString(2, targetStatus);
      ps.setTimestamp(3, Timestamp.from(now));
      ps.setLong(4, fileId);
      ps.setLong(5, tenantId);
      ps.setInt(6, expectedVersion);
      if (ps.executeUpdate() != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
    return findFile(tenantId, fileId);
  }

  public FileBindingRecord bindFile(
      long tenantId, long userId, long fileId, String businessType, long businessId, String tag) throws SQLException {
    if (businessType == null || businessType.isBlank() || businessId <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    FileObjectRecord file = findFile(tenantId, fileId);
    if (!"AVAILABLE".equals(file.status())) {
      throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
    }
    long id = idGenerator.getAsLong();
    String cleanTag = (tag != null && !tag.isBlank()) ? tag.trim() : "ATTACHMENT";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO file_binding (id, tenant_id, file_id, business_type, business_id, tag, bound_by, created_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setLong(3, fileId);
      ps.setString(4, businessType.trim());
      ps.setLong(5, businessId);
      ps.setString(6, cleanTag);
      ps.setLong(7, userId);
      ps.setTimestamp(8, Timestamp.from(clock.instant()));
      ps.executeUpdate();
    }
    return new FileBindingRecord(id, tenantId, fileId, businessType.trim(), businessId, cleanTag, userId);
  }

  public List<FileBindingRecord> listBindings(long tenantId, String businessType, long businessId) throws SQLException {
    List<FileBindingRecord> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, file_id, business_type, business_id, tag, bound_by "
                 + "FROM file_binding WHERE tenant_id=? AND business_type=? AND business_id=? ORDER BY id ASC")) {
      ps.setLong(1, tenantId);
      ps.setString(2, businessType);
      ps.setLong(3, businessId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new FileBindingRecord(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("file_id"),
              rs.getString("business_type"), rs.getLong("business_id"),
              rs.getString("tag"), rs.getLong("bound_by")));
        }
      }
    }
    return List.copyOf(list);
  }

  public FileObjectRecord findFileForTenant(long tenantId, long fileId) throws SQLException {
    return findFile(tenantId, fileId);
  }

  private FileObjectRecord findFile(long tenantId, long fileId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, object_key, bucket, original_name, content_type, size_bytes, "
                 + "sha256, virus_scan_status, status, version FROM file_object WHERE id=? AND tenant_id=?")) {
      ps.setLong(1, fileId);
      ps.setLong(2, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        return new FileObjectRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("object_key"),
            rs.getString("bucket"), rs.getString("original_name"), rs.getString("content_type"),
            rs.getLong("size_bytes"), rs.getString("sha256"), rs.getString("virus_scan_status"),
            rs.getString("status"), rs.getInt("version"));
      }
    }
  }

  private static void reserveStorageQuotaIfPresent(Connection conn, long tenantId, long sizeBytes) throws SQLException {
    long maxBytes;
    long usedBytes;
    int version;
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT max_storage_bytes, used_storage_bytes, version FROM tenant_storage_quota WHERE tenant_id=?")) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return;
        }
        maxBytes = rs.getLong("max_storage_bytes");
        usedBytes = rs.getLong("used_storage_bytes");
        version = rs.getInt("version");
      }
    }
    if (usedBytes + sizeBytes > maxBytes) {
      throw new BusinessException(CommonErrors.TENANT_QUOTA_EXCEEDED);
    }
    try (PreparedStatement upd = conn.prepareStatement(
        "UPDATE tenant_storage_quota SET used_storage_bytes=used_storage_bytes+?, version=version+1 "
            + "WHERE tenant_id=? AND used_storage_bytes+?<=max_storage_bytes AND version=?")) {
      upd.setLong(1, sizeBytes);
      upd.setLong(2, tenantId);
      upd.setLong(3, sizeBytes);
      upd.setInt(4, version);
      if (upd.executeUpdate() != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }
}
