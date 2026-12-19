package com.company.alop.infra.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Infrastructure service managing versioned config dictionaries, database health probes,
 * opaque secret references (never plaintext secrets), and runtime metadata.
 */
public class SystemInfraService {

  private final DataSource dataSource;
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
    this(dataSource, DEFAULT_IDS::nextId,
        Clock.systemUTC(), serviceName, activeProfile);
  }

  public SystemInfraService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, String serviceName, String activeProfile) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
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
    Instant now = clock.instant();

    try (Connection conn = dataSource.getConnection()) {
      if (expectedVersion == null) {
        long id = idGenerator.getAsLong();
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO system_config (id, tenant_id, config_key, config_value, value_type, status, version, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, 'ACTIVE', 0, ?)")) {
          ps.setLong(1, id);
          ps.setLong(2, tenantId);
          ps.setString(3, cleanKey);
          ps.setString(4, configValue);
          ps.setString(5, cleanType);
          ps.setTimestamp(6, Timestamp.from(now));
          ps.executeUpdate();
          return new ConfigEntry(id, tenantId, cleanKey, configValue, cleanType, "ACTIVE", 0);
        }
      }
      try (PreparedStatement ps = conn.prepareStatement(
          "UPDATE system_config SET config_value=?, value_type=?, version=version+1, updated_at=? "
              + "WHERE tenant_id=? AND config_key=? AND version=?")) {
        ps.setString(1, configValue);
        ps.setString(2, cleanType);
        ps.setTimestamp(3, Timestamp.from(now));
        ps.setLong(4, tenantId);
        ps.setString(5, cleanKey);
        ps.setInt(6, expectedVersion);
        if (ps.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return findConfig(conn, tenantId, cleanKey);
    }
  }

  public List<ConfigEntry> listConfigs(long tenantId) throws SQLException {
    List<ConfigEntry> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, config_key, config_value, value_type, status, version "
                 + "FROM system_config WHERE tenant_id=? ORDER BY config_key ASC")) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new ConfigEntry(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("config_key"),
              rs.getString("config_value"), rs.getString("value_type"),
              rs.getString("status"), rs.getInt("version")));
        }
      }
    }
    return List.copyOf(list);
  }

  public DictItem createDictItem(
      long tenantId, String dictType, String itemCode, String itemLabel, int sortOrder) throws SQLException {
    if (tenantId <= 0 || dictType == null || dictType.isBlank()
        || itemCode == null || itemCode.isBlank() || itemLabel == null || itemLabel.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long id = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO system_dict (id, tenant_id, dict_type, item_code, item_label, sort_order, status) "
                 + "VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, dictType.trim());
      ps.setString(4, itemCode.trim());
      ps.setString(5, itemLabel.trim());
      ps.setInt(6, sortOrder);
      ps.executeUpdate();
    }
    return new DictItem(id, tenantId, dictType.trim(), itemCode.trim(), itemLabel.trim(), sortOrder, "ACTIVE");
  }

  public List<DictItem> listDictItems(long tenantId, String dictType) throws SQLException {
    List<DictItem> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, dict_type, item_code, item_label, sort_order, status "
                 + "FROM system_dict WHERE tenant_id=? AND dict_type=? AND status='ACTIVE' "
                 + "ORDER BY sort_order ASC, id ASC")) {
      ps.setLong(1, tenantId);
      ps.setString(2, dictType);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new DictItem(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("dict_type"),
              rs.getString("item_code"), rs.getString("item_label"),
              rs.getInt("sort_order"), rs.getString("status")));
        }
      }
    }
    return List.copyOf(list);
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
    Instant now = clock.instant();
    String preview = (maskedPreview != null && !maskedPreview.isBlank()) ? maskedPreview.trim() : "****";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO secret_ref (id, tenant_id, secret_key, provider, vault_path, key_version, "
                 + "masked_preview, status, version, updated_at) VALUES (?, ?, ?, ?, ?, 1, ?, 'ACTIVE', 0, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, secretKey.trim());
      ps.setString(4, provider.trim());
      ps.setString(5, vaultPath.trim());
      ps.setString(6, preview);
      ps.setTimestamp(7, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new SecretRefRecord(id, tenantId, secretKey.trim(), provider.trim(),
        vaultPath.trim(), 1, preview, "ACTIVE", 0);
  }

  public SecretRefRecord rotateSecretRef(
      long tenantId, String secretKey, String newVaultPath, int expectedVersion) throws SQLException {
    if (newVaultPath == null || (!newVaultPath.trim().startsWith("vault://") && !newVaultPath.trim().startsWith("kms://"))) {
      throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
    }
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      try (PreparedStatement ps = conn.prepareStatement(
          "UPDATE secret_ref SET vault_path=?, key_version=key_version+1, version=version+1, updated_at=? "
              + "WHERE tenant_id=? AND secret_key=? AND status='ACTIVE' AND version=?")) {
        ps.setString(1, newVaultPath.trim());
        ps.setTimestamp(2, Timestamp.from(now));
        ps.setLong(3, tenantId);
        ps.setString(4, secretKey.trim());
        ps.setInt(5, expectedVersion);
        if (ps.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT id, tenant_id, secret_key, provider, vault_path, key_version, masked_preview, status, version "
              + "FROM secret_ref WHERE tenant_id=? AND secret_key=?")) {
        ps.setLong(1, tenantId);
        ps.setString(2, secretKey.trim());
        try (ResultSet rs = ps.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
          }
          return new SecretRefRecord(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("secret_key"),
              rs.getString("provider"), rs.getString("vault_path"), rs.getInt("key_version"),
              rs.getString("masked_preview"), rs.getString("status"), rs.getInt("version"));
        }
      }
    }
  }

  public HealthProbeResult checkHealth() {
    Instant t0 = clock.instant();
    boolean reachable = false;
    try (Connection conn = dataSource.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT 1")) {
      reachable = rs.next() && rs.getInt(1) == 1;
    } catch (SQLException ignored) {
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

  private static ConfigEntry findConfig(Connection conn, long tenantId, String key) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id, tenant_id, config_key, config_value, value_type, status, version "
            + "FROM system_config WHERE tenant_id=? AND config_key=?")) {
      ps.setLong(1, tenantId);
      ps.setString(2, key);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        return new ConfigEntry(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("config_key"),
            rs.getString("config_value"), rs.getString("value_type"),
            rs.getString("status"), rs.getInt("version"));
      }
    }
  }
}
