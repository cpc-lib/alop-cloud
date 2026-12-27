package cc.ivera.alop.infra.infrastructure.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoMode;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.ResolvedCredential;
import cc.ivera.alop.infra.infrastructure.geo.TenantAwareGeoCredentialResolver.GeoConfigView;
import cc.ivera.alop.infra.infrastructure.geo.TenantAwareGeoCredentialResolver.UpsertGeoConfigCmd;
import cc.ivera.alop.infra.infrastructure.persistence.mapper.TenantGeoConfigMapper;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TenantAwareGeoCredentialResolverTest {

  private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);

  private static final AtomicLong DB_SEQ = new AtomicLong(1);
  private SqlSessionFactory ssf;
  private final AtomicLong ids = new AtomicLong(1000L);

  @BeforeEach
  void setUp() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:geo_" + DB_SEQ.incrementAndGet() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    ds.setUser("sa");
    ds.setPassword("");
    try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
      s.execute("""
          CREATE TABLE tenant_geo_config (
            id BIGINT NOT NULL PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            mode VARCHAR(32) NOT NULL DEFAULT 'PLATFORM_MANAGED',
            provider VARCHAR(32) NOT NULL DEFAULT 'AMAP',
            credential_ref VARCHAR(255) NULL,
            monthly_quota INT NOT NULL DEFAULT 5000,
            status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
            version INT NOT NULL DEFAULT 0,
            updated_at TIMESTAMP NOT NULL,
            UNIQUE KEY uk_tenant_geo_config_tenant (tenant_id)
          )
          """);
    }
    ssf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(TenantGeoConfigMapper.class), List.of("mapper/TenantGeoConfigMapper.xml"));
  }

  @Test
  void resolve_publicPoolAlwaysUsesPlatformManaged() {
    Map<String, String> env = Map.of("TENANT_100_KEY", "t-key-100");
    TenantAwareGeoCredentialResolver resolver = new TenantAwareGeoCredentialResolver(
        ssf, ids::incrementAndGet, FIXED_CLOCK, "platform-key", 5000, env::get);

    resolver.upsertConfig(100L, new UpsertGeoConfigCmd(GeoMode.TENANT_DIRECT, "env://TENANT_100_KEY", 1000, "ACTIVE", null));

    Optional<ResolvedCredential> pub = resolver.resolve(0L);
    assertTrue(pub.isPresent());
    assertEquals(GeoMode.PLATFORM_MANAGED, pub.get().mode());
    assertEquals("platform-key", pub.get().apiKey());
    assertEquals(5000, pub.get().monthlyQuota());
  }

  @Test
  void resolve_tenantDirectWinsAndBypassesPlatformQuota() {
    Map<String, String> env = Map.of("TENANT_100_KEY", "direct-key-100");
    TenantAwareGeoCredentialResolver resolver = new TenantAwareGeoCredentialResolver(
        ssf, ids::incrementAndGet, FIXED_CLOCK, "platform-key", 5000, env::get);

    GeoConfigView saved = resolver.upsertConfig(
        100L, new UpsertGeoConfigCmd(GeoMode.TENANT_DIRECT, "env://TENANT_100_KEY", 1000, "ACTIVE", null));
    assertTrue(saved.tenantDirectActive());
    assertEquals(0, saved.version());

    Optional<ResolvedCredential> resolved = resolver.resolve(100L);
    assertTrue(resolved.isPresent());
    assertEquals(GeoMode.TENANT_DIRECT, resolved.get().mode());
    assertEquals("direct-key-100", resolved.get().apiKey());
    assertEquals(0, resolved.get().monthlyQuota());
  }

  @Test
  void resolve_fallsBackToPlatformWhenTenantDirectRefUnresolvable() {
    TenantAwareGeoCredentialResolver resolver = new TenantAwareGeoCredentialResolver(
        ssf, ids::incrementAndGet, FIXED_CLOCK, "platform-key", 5000, k -> null);

    GeoConfigView saved = resolver.upsertConfig(
        100L, new UpsertGeoConfigCmd(GeoMode.TENANT_DIRECT, "env://MISSING_VAR", 800, "ACTIVE", null));
    assertFalse(saved.tenantDirectActive());

    Optional<ResolvedCredential> resolved = resolver.resolve(100L);
    assertTrue(resolved.isPresent());
    assertEquals(GeoMode.PLATFORM_MANAGED, resolved.get().mode());
    assertEquals("platform-key", resolved.get().apiKey());
    assertEquals(800, resolved.get().monthlyQuota());
  }

  @Test
  void upsert_incrementsOptimisticVersion() {
    TenantAwareGeoCredentialResolver resolver = new TenantAwareGeoCredentialResolver(
        ssf, ids::incrementAndGet, FIXED_CLOCK, "platform-key", 5000, k -> null);

    GeoConfigView v0 = resolver.upsertConfig(
        200L, new UpsertGeoConfigCmd(GeoMode.PLATFORM_MANAGED, null, 2000, "ACTIVE", null));
    assertEquals(0, v0.version());

    GeoConfigView v1 = resolver.upsertConfig(
        200L, new UpsertGeoConfigCmd(GeoMode.PLATFORM_MANAGED, null, 3000, "ACTIVE", 0));
    assertEquals(1, v1.version());
    assertEquals(3000, v1.monthlyQuota());
  }
}
