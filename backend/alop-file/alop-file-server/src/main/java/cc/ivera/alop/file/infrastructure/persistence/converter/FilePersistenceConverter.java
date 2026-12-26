package cc.ivera.alop.file.infrastructure.persistence.converter;

import cc.ivera.alop.file.api.enums.FileStatus;
import cc.ivera.alop.file.api.enums.VirusScanStatus;
import cc.ivera.alop.file.domain.binding.FileBinding;
import cc.ivera.alop.file.domain.fileobject.FileObject;
import cc.ivera.alop.file.domain.metadata.FileMetadata;
import cc.ivera.alop.file.domain.model.ObjectKey;
import cc.ivera.alop.file.domain.quota.TenantStorageQuota;
import cc.ivera.alop.file.infrastructure.persistence.entity.FileBindingEntity;
import cc.ivera.alop.file.infrastructure.persistence.entity.FileBindingRowEntity;
import cc.ivera.alop.file.infrastructure.persistence.entity.FileObjectEntity;
import cc.ivera.alop.file.infrastructure.persistence.entity.FileObjectRowEntity;
import cc.ivera.alop.file.infrastructure.persistence.entity.FileQuotaRowEntity;
import cc.ivera.alop.file.infrastructure.persistence.entity.TenantStorageQuotaEntity;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;

/** Converts between MyBatis row maps, persistence entities, and pure domain aggregates. */
public final class FilePersistenceConverter {

  private FilePersistenceConverter() {
  }

  public static FileObjectEntity toFileObjectEntity(FileObjectRowEntity row) {
    if (row == null) {
      return null;
    }
    return new FileObjectEntity(
        row.getId(),
        row.getTenantId(),
        row.getObjectKey(),
        row.getBucket(),
        row.getOriginalName(),
        row.getContentType(),
        row.getSizeBytes(),
        row.getSha256(),
        row.getVirusScanStatus(),
        row.getStatus(),
        1L,
        row.getVersion() == null ? 0 : row.getVersion(),
        null,
        null);
  }

  public static FileObjectEntity toFileObjectEntity(Map<String, Object> row) {
    if (row == null) {
      return null;
    }
    return new FileObjectEntity(
        asLong(row, "id"),
        asLong(row, "tenant_id"),
        asString(row, "object_key"),
        asString(row, "bucket"),
        asString(row, "original_name"),
        asString(row, "content_type"),
        asLong(row, "size_bytes"),
        asString(row, "sha256"),
        asString(row, "virus_scan_status"),
        asString(row, "status"),
        asLongOrDefault(row, "uploaded_by", 1L),
        asInt(row, "version"),
        asLocalDateTime(row, "created_at"),
        asLocalDateTime(row, "updated_at"));
  }

  public static FileObjectEntity toEntity(FileObject file) {
    return new FileObjectEntity(
        file.id(),
        file.tenantId(),
        file.objectKey().value(),
        file.metadata().bucket(),
        file.metadata().originalName(),
        file.metadata().contentType(),
        file.metadata().sizeBytes(),
        file.metadata().sha256(),
        file.virusScanStatus().name(),
        file.status().name(),
        file.uploadedBy(),
        file.version(),
        toUtc(file.createdAt()),
        toUtc(file.updatedAt()));
  }

  public static FileObject toDomain(FileObjectEntity entity) {
    if (entity == null) {
      return null;
    }
    Instant created = entity.createdAt() == null ? Instant.EPOCH : entity.createdAt().toInstant(ZoneOffset.UTC);
    Instant updated = entity.updatedAt() == null ? created : entity.updatedAt().toInstant(ZoneOffset.UTC);
    return new FileObject(
        entity.id(),
        entity.tenantId(),
        new ObjectKey(entity.objectKey()),
        new FileMetadata(entity.bucket(), entity.originalName(), entity.contentType(),
            entity.sizeBytes(), entity.sha256()),
        VirusScanStatus.fromWire(entity.virusScanStatus()),
        FileStatus.fromWire(entity.status()),
        entity.uploadedBy(),
        entity.version(),
        created,
        updated);
  }

  public static FileBindingEntity toFileBindingEntity(FileBindingRowEntity row) {
    if (row == null) {
      return null;
    }
    return new FileBindingEntity(
        row.getId(),
        row.getTenantId(),
        row.getFileId(),
        row.getBusinessType(),
        row.getBusinessId(),
        row.getTag(),
        row.getBoundBy(),
        null);
  }

  public static FileBindingEntity toFileBindingEntity(Map<String, Object> row) {
    if (row == null) {
      return null;
    }
    return new FileBindingEntity(
        asLong(row, "id"),
        asLong(row, "tenant_id"),
        asLong(row, "file_id"),
        asString(row, "business_type"),
        asLong(row, "business_id"),
        asString(row, "tag"),
        asLong(row, "bound_by"),
        asLocalDateTime(row, "created_at"));
  }

  public static FileBinding toDomain(FileBindingEntity entity) {
    if (entity == null) {
      return null;
    }
    Instant created = entity.createdAt() == null ? Instant.EPOCH : entity.createdAt().toInstant(ZoneOffset.UTC);
    return new FileBinding(
        entity.id(),
        entity.tenantId(),
        entity.fileId(),
        entity.businessType(),
        entity.businessId(),
        entity.tag(),
        entity.boundBy(),
        created);
  }

  public static TenantStorageQuotaEntity toQuotaEntity(long tenantId, FileQuotaRowEntity row) {
    if (row == null) {
      return null;
    }
    return new TenantStorageQuotaEntity(
        tenantId,
        row.getMaxStorageBytes(),
        row.getUsedStorageBytes(),
        row.getVersion() == null ? 0 : row.getVersion());
  }

  public static TenantStorageQuotaEntity toQuotaEntity(long tenantId, Map<String, Object> row) {
    if (row == null) {
      return null;
    }
    long resolvedTenantId = col(row, "tenant_id") != null ? asLong(row, "tenant_id") : tenantId;
    return new TenantStorageQuotaEntity(
        resolvedTenantId,
        asLong(row, "max_storage_bytes"),
        asLong(row, "used_storage_bytes"),
        asInt(row, "version"));
  }

  public static TenantStorageQuota toDomain(TenantStorageQuotaEntity entity) {
    if (entity == null) {
      return null;
    }
    return new TenantStorageQuota(
        entity.tenantId(),
        entity.maxStorageBytes(),
        entity.usedStorageBytes(),
        entity.version());
  }

  public static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String key) {
    if (row.containsKey(key)) {
      return row.get(key);
    }
    return row.get(key.toUpperCase(Locale.ROOT));
  }

  private static long asLong(Map<String, Object> row, String key) {
    Object val = col(row, key);
    if (val instanceof Number n) {
      return n.longValue();
    }
    throw new IllegalStateException("Missing numeric column: " + key);
  }

  private static long asLongOrDefault(Map<String, Object> row, String key, long defaultValue) {
    Object val = col(row, key);
    return (val instanceof Number n) ? n.longValue() : defaultValue;
  }

  private static int asInt(Map<String, Object> row, String key) {
    Object val = col(row, key);
    if (val instanceof Number n) {
      return n.intValue();
    }
    throw new IllegalStateException("Missing integer column: " + key);
  }

  private static String asString(Map<String, Object> row, String key) {
    Object val = col(row, key);
    return val == null ? null : val.toString();
  }

  private static LocalDateTime asLocalDateTime(Map<String, Object> row, String key) {
    Object val = col(row, key);
    if (val == null) {
      return null;
    }
    if (val instanceof LocalDateTime ldt) {
      return ldt;
    }
    if (val instanceof Timestamp ts) {
      return ts.toLocalDateTime();
    }
    return null;
  }
}
