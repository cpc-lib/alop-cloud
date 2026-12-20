package com.company.alop.infra.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.infra.infrastructure.persistence.mapper.SystemInfraMapper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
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
 * Infrastructure service (MyBatis-Plus + XML) managing versioned config dictionaries,
 * database health probes, opaque secret references (never plaintext secrets), and runtime metadata.
 */
public class SystemInfraService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final Instant startedAt;
  private final String serviceName;
  private final String activeProfile;

  public record ConfigEntry(
      long id, long tenantId, String configKey, String configValue, String valueType, String status, int version) {}

  public record DictItem(
      long id, long tenantId, String dictType, String itemCode, String itemLabel, int sortOrder, String status) {}

  public record SecretRefRecord(
      long id, long tenantId, String secretKey, String provider, String vaultPath,
      int keyVersion, String maskedPreview, String status, int version) {}

  public record HealthProbeResult(
      String status, boolean dbReachable, long dbLatencyMs, long uptimeSeconds, Instant checkedAt) {}

  public record RuntimeMetadata(
      String serviceName, String activeProfile, String javaVersion, String osName,
      long uptimeSeconds, Instant serverTimeUtc) {}

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(24);

  public SystemInfraService(DataSource dataSource, String serviceName, String activeProfile) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC(), serviceName, activeProfile);
  }

  public SystemInfraService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, String serviceName, String activeProfile) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(SystemInfraMapper.class),
        List.of("mapper/SystemInfraMapper.xml")), idGenerator, clock, serviceName, activeProfile);
  }

  public SystemInfraService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock,
      String serviceName, String activeProfile) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.startedAt = this.clock.instant();
    this.serviceName = (serviceName != null && !serviceName.isBlank()) ? serviceName.trim() : "alop-infra";
    this.activeProfile = (activeProfile != null && !activeProfile.isBlank()) ? activeProfile.trim() : "default";
  }

  public ConfigEntry upsertConfig(
      long tenantId, String configKey, String configValue, String valueType, Integer expectedVersion)
      throws SQLException {
    if (tenantId <= 0 || configKey == null || configKey.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    String cleanKey = configKey.trim();
    String cleanType = (valueType != null && !valueType.isBlank()) ? valueType.trim() : "STRING";
    LocalDateTime now = toUtc(clock.instant());

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      SystemInfraMapper mapper = session.getMapper(SystemInfraMapper.class);
      if (expectedVersion == null) {
        long id = idGenerator.getAsLong();
        mapper.insertConfig(id, tenantId, cleanKey, configValue, cleanType, now);
        return new ConfigEntry(id, tenantId, cleanKey, configValue, cleanType, "ACTIVE", 0);
      }
      if (mapper.updateConfigCas(tenantId, cleanKey, configValue, cleanType, expectedVersion, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return mapConfig(mapper.findConfig(tenantId, cleanKey));
    }
  }

  public List<ConfigEntry> listConfigs(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(SystemInfraMapper.class).listConfigs(tenantId).stream()
          .map(SystemInfraService::mapConfig)
          .toList();
    }
  }

  public DictItem createDictItem(
      long tenantId, String dictType, String itemCode, String itemLabel, int sortOrder) throws SQLException {
    if (tenantId <= 0 || dictType == null || dictType.isBlank()
        || itemCode == null || itemCode.isBlank() || itemLabel == null || itemLabel.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(SystemInfraMapper.class).insertDictItem(
          id, tenantId, dictType.trim(), itemCode.trim(), itemLabel.trim(), sortOrder);
    }
    return new DictItem(id, tenantId, dictType.trim(), itemCode.trim(), itemLabel.trim(), sortOrder, "ACTIVE");
  }

  public List<DictItem> listDictItems(long tenantId, String dictType) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(SystemInfraMapper.class).listDictItems(tenantId, dictType).stream()
          .map(r -> new DictItem(
              ((Number) col(r, "id")).longValue(),
              ((Number) col(r, "tenant_id")).longValue(),
              (String) col(r, "dict_type"),
              (String) col(r, "item_code"),
              (String) col(r, "item_label"),
              ((Number) col(r, "sort_order")).intValue(),
              (String) col(r, "status")))
          .toList();
    }
  }

  /** Registers an opaque KMS/Vault secret reference (rejects raw plaintext inputs). */
  public SecretRefRecord registerSecretRef(
      long tenantId, String secretKey, String provider, String vaultPath, String maskedPreview)
      throws SQLException {
    if (tenantId <= 0 || secretKey == null || secretKey.isBlank()
        || provider == null || provider.isBlank() || vaultPath == null || vaultPath.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    if (!vaultPath.trim().startsWith("vault://") && !vaultPath.trim().startsWith("kms://")) {
      throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
    }
    long id = idGenerator.getAsLong();
    String preview = (maskedPreview != null && !maskedPreview.isBlank()) ? maskedPreview.trim() : "****";
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(SystemInfraMapper.class).insertSecretRef(
          id, tenantId, secretKey.trim(), provider.trim(), vaultPath.trim(), preview, toUtc(clock.instant()));
    }
    return new SecretRefRecord(id, tenantId, secretKey.trim(), provider.trim(),
        vaultPath.trim(), 1, preview, "ACTIVE", 0);
  }

  public SecretRefRecord rotateSecretRef(
      long tenantId, String secretKey, String newVaultPath, int expectedVersion) throws SQLException {
    if (newVaultPath == null || (!newVaultPath.trim().startsWith("vault://") && !newVaultPath.trim().startsWith("kms://"))) {
      throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      SystemInfraMapper mapper = session.getMapper(SystemInfraMapper.class);
      if (mapper.rotateSecretRefCas(
          tenantId, secretKey.trim(), newVaultPath.trim(), expectedVersion, toUtc(clock.instant())) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      Map<String, Object> row = mapper.findSecretRef(tenantId, secretKey.trim());
      if (row == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      return new SecretRefRecord(
          ((Number) col(row, "id")).longValue(),
          ((Number) col(row, "tenant_id")).longValue(),
          (String) col(row, "secret_key"),
          (String) col(row, "provider"),
          (String) col(row, "vault_path"),
          ((Number) col(row, "key_version")).intValue(),
          (String) col(row, "masked_preview"),
          (String) col(row, "status"),
          ((Number) col(row, "version")).intValue());
    }
  }

  public HealthProbeResult checkHealth() {
    Instant t0 = clock.instant();
    boolean reachable = false;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Integer res = session.getMapper(SystemInfraMapper.class).ping();
      reachable = res != null && res == 1;
    } catch (RuntimeException ignored) {
      reachable = false;
    }
    Instant now = clock.instant();
    long latencyMs = Math.max(0L, Duration.between(t0, now).toMillis());
    long uptimeSec = Math.max(0L, Duration.between(startedAt, now).toSeconds());
    return new HealthProbeResult(reachable ? "UP" : "DOWN", reachable, latencyMs, uptimeSec, now);
  }

  public RuntimeMetadata runtimeMetadata() {
    Instant now = clock.instant();
    return new RuntimeMetadata(
        serviceName,
        activeProfile,
        System.getProperty("java.version"),
        System.getProperty("os.name"),
        Math.max(0L, Duration.between(startedAt, now).toSeconds()),
        now);
  }

  private static ConfigEntry mapConfig(Map<String, Object> r) {
    if (r == null) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    return new ConfigEntry(
        ((Number) col(r, "id")).longValue(),
        ((Number) col(r, "tenant_id")).longValue(),
        (String) col(r, "config_key"),
        (String) col(r, "config_value"),
        (String) col(r, "value_type"),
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
