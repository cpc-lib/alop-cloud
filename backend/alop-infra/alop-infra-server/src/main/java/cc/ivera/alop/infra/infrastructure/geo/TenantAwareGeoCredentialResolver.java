package cc.ivera.alop.infra.infrastructure.geo;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCredentialResolver;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoMode;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.ResolvedCredential;
import cc.ivera.alop.infra.infrastructure.persistence.entity.TenantGeoConfigRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.mapper.TenantGeoConfigMapper;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongSupplier;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Multi-tenant credential resolver for AMap georegeo:
 * 1. Anonymous/public C-end requests (tenantId <= 0) always use PLATFORM_MANAGED.
 * 2. Active TENANT_DIRECT config with a resolvable credential_ref (env://VAR_NAME) wins over platform key
 *    and bypasses platform quota limits.
 * 3. Missing, disabled, or unresolvable TENANT_DIRECT falls back safely to PLATFORM_MANAGED.
 */
public class TenantAwareGeoCredentialResolver implements GeoCredentialResolver {

  public record GeoConfigView(
      long tenantId,
      GeoMode mode,
      String provider,
      String credentialRef,
      int monthlyQuota,
      String status,
      int version,
      boolean tenantDirectActive,
      boolean platformFallbackConfigured) {}

  public record UpsertGeoConfigCmd(
      GeoMode mode,
      String credentialRef,
      Integer monthlyQuota,
      String status,
      Integer expectedVersion) {}

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final String platformApiKey;
  private final int defaultMonthlyQuota;
  private final Function<String, String> envLookup;

  public TenantAwareGeoCredentialResolver(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      String platformApiKey,
      int defaultMonthlyQuota) {
    this(sqlSessionFactory, idGenerator, clock, platformApiKey, defaultMonthlyQuota, System::getenv);
  }

  public TenantAwareGeoCredentialResolver(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      String platformApiKey,
      int defaultMonthlyQuota,
      Function<String, String> envLookup) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.platformApiKey = platformApiKey == null ? "" : platformApiKey.trim();
    this.defaultMonthlyQuota = defaultMonthlyQuota > 0 ? defaultMonthlyQuota : 5000;
    this.envLookup = Objects.requireNonNull(envLookup, "envLookup must not be null");
  }

  @Override
  public Optional<ResolvedCredential> resolve(long tenantId) {
    TenantGeoConfigRowEntity cfg = tenantId > 0 ? findRow(tenantId) : null;
    if (cfg != null
        && "ACTIVE".equalsIgnoreCase(cfg.getStatus())
        && GeoMode.TENANT_DIRECT.name().equalsIgnoreCase(cfg.getMode())) {
      Optional<String> tenantKey = resolveCredentialRef(cfg.getCredentialRef());
      if (tenantKey.isPresent()) {
        // TENANT_DIRECT bills directly to tenant's AMap account; bypass platform quota (0 = unlimited).
        return Optional.of(new ResolvedCredential(GeoMode.TENANT_DIRECT, tenantKey.get(), 0));
      }
    }

    if (platformApiKey.isBlank()) {
      return Optional.empty();
    }
    int quota = (cfg != null && cfg.getMonthlyQuota() != null && cfg.getMonthlyQuota() > 0)
        ? cfg.getMonthlyQuota()
        : defaultMonthlyQuota;
    return Optional.of(new ResolvedCredential(GeoMode.PLATFORM_MANAGED, platformApiKey, quota));
  }

  public GeoConfigView getConfig(long tenantId) {
    TenantGeoConfigRowEntity cfg = findRow(tenantId);
    boolean platformConfigured = !platformApiKey.isBlank();
    if (cfg == null) {
      return new GeoConfigView(
          tenantId, GeoMode.PLATFORM_MANAGED, "AMAP", null, defaultMonthlyQuota,
          "ACTIVE", 0, false, platformConfigured);
    }
    GeoMode mode = parseMode(cfg.getMode());
    boolean directActive = mode == GeoMode.TENANT_DIRECT
        && "ACTIVE".equalsIgnoreCase(cfg.getStatus())
        && resolveCredentialRef(cfg.getCredentialRef()).isPresent();
    return new GeoConfigView(
        tenantId,
        mode,
        cfg.getProvider() == null ? "AMAP" : cfg.getProvider(),
        cfg.getCredentialRef(),
        cfg.getMonthlyQuota() == null ? defaultMonthlyQuota : cfg.getMonthlyQuota(),
        cfg.getStatus() == null ? "ACTIVE" : cfg.getStatus(),
        cfg.getVersion() == null ? 0 : cfg.getVersion(),
        directActive,
        platformConfigured);
  }

  public GeoConfigView upsertConfig(long tenantId, UpsertGeoConfigCmd cmd) {
    GeoMode mode = cmd.mode() == null ? GeoMode.PLATFORM_MANAGED : cmd.mode();
    String credRef = (cmd.credentialRef() == null || cmd.credentialRef().isBlank())
        ? null
        : cmd.credentialRef().trim();
    if (mode == GeoMode.TENANT_DIRECT && (credRef == null || (!credRef.startsWith("env://") && !credRef.startsWith("vault://")))) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    int quota = (cmd.monthlyQuota() == null || cmd.monthlyQuota() <= 0)
        ? defaultMonthlyQuota
        : cmd.monthlyQuota();
    String status = (cmd.status() == null || cmd.status().isBlank()) ? "ACTIVE" : cmd.status().trim().toUpperCase();
    LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        TenantGeoConfigMapper mapper = session.getMapper(TenantGeoConfigMapper.class);
        TenantGeoConfigRowEntity existing = mapper.findByTenantId(tenantId);
        if (existing == null) {
          TenantGeoConfigRowEntity row = new TenantGeoConfigRowEntity();
          row.setId(idGenerator.getAsLong());
          row.setTenantId(tenantId);
          row.setMode(mode.name());
          row.setProvider("AMAP");
          row.setCredentialRef(credRef);
          row.setMonthlyQuota(quota);
          row.setStatus(status);
          row.setUpdatedAt(now);
          try {
            mapper.insert(row);
          } catch (RuntimeException dupEx) {
            if (isDuplicateKey(dupEx)) {
              throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
            }
            throw dupEx;
          }
        } else {
          if (cmd.expectedVersion() == null) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          int updated = mapper.updateCas(
              tenantId, mode.name(), "AMAP", credRef, quota, status, cmd.expectedVersion(), now);
          if (updated != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
    return getConfig(tenantId);
  }

  /**
   * Resolves secret references safely without ever storing plaintext API keys in DB.
   * Supports env://VAR_NAME; vault:// is reserved for production External Secrets / Vault wiring.
   */
  Optional<String> resolveCredentialRef(String ref) {
    if (ref == null || ref.isBlank()) {
      return Optional.empty();
    }
    String trimmed = ref.trim();
    if (trimmed.startsWith("env://")) {
      String varName = trimmed.substring("env://".length()).trim();
      if (varName.isEmpty()) {
        return Optional.empty();
      }
      String val = envLookup.apply(varName);
      return (val == null || val.isBlank()) ? Optional.empty() : Optional.of(val.trim());
    }
    return Optional.empty();
  }

  private TenantGeoConfigRowEntity findRow(long tenantId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(TenantGeoConfigMapper.class).findByTenantId(tenantId);
    } catch (RuntimeException ex) {
      // Fail-safe fallback to PLATFORM_MANAGED if extension table is not yet migrated.
      return null;
    }
  }

  private static GeoMode parseMode(String raw) {
    if (GeoMode.TENANT_DIRECT.name().equalsIgnoreCase(raw)) {
      return GeoMode.TENANT_DIRECT;
    }
    return GeoMode.PLATFORM_MANAGED;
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
}
