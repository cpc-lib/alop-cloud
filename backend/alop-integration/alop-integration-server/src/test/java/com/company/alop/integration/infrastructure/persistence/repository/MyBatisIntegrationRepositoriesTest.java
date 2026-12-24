package com.company.alop.integration.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.integration.api.enums.CredentialStatus;
import com.company.alop.integration.api.enums.ProviderStatus;
import com.company.alop.integration.api.enums.ProviderType;
import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.provider.ExternalProvider;
import com.company.alop.integration.domain.webhook.WebhookEndpoint;
import com.company.alop.integration.infrastructure.persistence.mapper.IntegrationDomainMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * H2 MySQL-mode integration test verifying {@link MyBatisExternalProviderRepository},
 * {@link MyBatisCredentialMetadataRepository}, and {@link MyBatisWebhookEndpointRepository}
 * against {@code V1__init.sql} and {@code V100__integration_domain_extension.sql}.
 */
class MyBatisIntegrationRepositoriesTest {

  private static final Instant T0 = Instant.parse("2026-12-23T05:00:00Z");
  private static final Instant T1 = Instant.parse("2026-12-23T05:05:00Z");
  private static final Instant T2 = Instant.parse("2026-12-23T05:10:00Z");
  private static final Instant EXP = Instant.parse("2027-12-23T05:00:00Z");

  private SqlSessionFactory sqlSessionFactory;

  @BeforeEach
  void setUp() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL(
        "jdbc:h2:mem:integration_repo_"
            + UUID.randomUUID().toString().replace("-", "")
            + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");

    Path repoRoot = locateRepoRoot();
    executeSqlScript(ds, repoRoot.resolve("spec/alop-v7.0/03-database/flyway/integration/V1__init.sql"));
    executeSqlScript(
        ds,
        repoRoot.resolve(
            "backend/alop-integration/alop-integration-server/src/main/resources/db/extensions/V100__integration_domain_extension.sql"));

    sqlSessionFactory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(IntegrationDomainMapper.class), List.of("mapper/IntegrationDomainMapper.xml"));
  }

  @Test
  void externalProviderRepositorySupportsCrudCasConflictAndTenantIsolation() {
    MyBatisExternalProviderRepository repo = new MyBatisExternalProviderRepository(sqlSessionFactory);

    ExternalProvider t10Provider = ExternalProvider.registerDraft(
        101L, 10L, "alipay-pay", "Alipay Payment", ProviderType.PAYMENT,
        "https://api.example.com/alipay", 501L, T0);
    repo.save(t10Provider);

    // Same provider_code allowed for a different tenant
    ExternalProvider t20Provider = ExternalProvider.registerDraft(
        102L, 20L, "alipay-pay", "Alipay Tenant 20", ProviderType.PAYMENT,
        "https://api.example.com/alipay-t20", 502L, T0);
    repo.save(t20Provider);

    // Tenant isolation on reads
    assertTrue(repo.findById(10L, 101L).isPresent());
    assertTrue(repo.findById(20L, 101L).isEmpty());
    assertEquals(101L, repo.findByCode(10L, "alipay-pay").orElseThrow().id());
    assertEquals(102L, repo.findByCode(20L, "alipay-pay").orElseThrow().id());
    assertTrue(repo.findByCode(30L, "alipay-pay").isEmpty());
    assertEquals(1, repo.findAllByTenant(10L).size());
    assertEquals(1, repo.findAllByTenant(20L).size());
    assertTrue(repo.findAllByTenant(30L).isEmpty());

    // Optimistic CAS update (0 -> 1)
    ExternalProvider loaded = repo.findById(10L, 101L).orElseThrow();
    loaded.activate(T1);
    repo.updateWithVersion(loaded, 0);

    ExternalProvider afterActivate = repo.findById(10L, 101L).orElseThrow();
    assertEquals(ProviderStatus.ACTIVE, afterActivate.status());
    assertEquals(1, afterActivate.version());
    assertEquals(T1, afterActivate.updatedAt());

    // Stale CAS conflict (expectedVersion=0 when DB has 1)
    loaded.markDegraded(T2);
    BusinessException conflict = assertThrows(
        BusinessException.class, () -> repo.updateWithVersion(loaded, 0));
    assertEquals(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT.code(), conflict.error().code());

    // Wrong tenant update rejected with PROVIDER_NOT_FOUND
    ExternalProvider spoofed = new ExternalProvider(
        101L, 20L, "alipay-pay", "Hijacked", ProviderType.PAYMENT,
        "https://evil.example.com", 501L, ProviderStatus.SUSPENDED, 2, T2);
    BusinessException notFound = assertThrows(
        BusinessException.class, () -> repo.updateWithVersion(spoofed, 1));
    assertEquals(IntegrationErrorCodes.PROVIDER_NOT_FOUND.code(), notFound.error().code());

    // Original row unchanged
    assertEquals(ProviderStatus.ACTIVE, repo.findById(10L, 101L).orElseThrow().status());
    assertEquals(1, repo.findById(10L, 101L).orElseThrow().version());
  }

  @Test
  void credentialMetadataRepositorySupportsCrudRotationCasConflictAndTenantIsolation() {
    MyBatisCredentialMetadataRepository repo = new MyBatisCredentialMetadataRepository(sqlSessionFactory);

    CredentialMetadata t10Cred = CredentialMetadata.register(
        201L, 10L, "alipay-pay", "primary-key", "vault://tenants/10/alipay/v1", EXP, T0);
    repo.save(t10Cred);

    CredentialMetadata t20Cred = CredentialMetadata.register(
        202L, 20L, "alipay-pay", "primary-key", "kms://tenants/20/alipay/v1", EXP, T0);
    repo.save(t20Cred);

    // Tenant isolation on reads
    assertTrue(repo.findById(10L, 201L).isPresent());
    assertTrue(repo.findById(20L, 201L).isEmpty());
    assertEquals(List.of(201L), repo.findByProviderCode(10L, "alipay-pay").stream().map(CredentialMetadata::id).toList());
    assertEquals(List.of(202L), repo.findByProviderCode(20L, "alipay-pay").stream().map(CredentialMetadata::id).toList());
    assertTrue(repo.findByProviderCode(30L, "alipay-pay").isEmpty());

    CredentialMetadata loaded = repo.findById(10L, 201L).orElseThrow();
    assertEquals("vault://tenants/10/alipay/v1", loaded.secretReference());
    assertEquals(1, loaded.keyVersion());
    assertEquals(CredentialStatus.ACTIVE, loaded.status());
    assertNull(loaded.revokeReason());
    assertEquals(0, loaded.version());

    // Rotate (0 -> 1 -> 2)
    loaded.beginRotation(T1);
    repo.updateWithVersion(loaded, 0);
    CredentialMetadata rotating = repo.findById(10L, 201L).orElseThrow();
    assertEquals(CredentialStatus.ROTATING, rotating.status());
    assertEquals(1, rotating.version());

    rotating.completeRotation("vault://tenants/10/alipay/v2", EXP.plusSeconds(3600), T2);
    repo.updateWithVersion(rotating, 1);

    CredentialMetadata rotated = repo.findById(10L, 201L).orElseThrow();
    assertEquals(CredentialStatus.ACTIVE, rotated.status());
    assertEquals("vault://tenants/10/alipay/v2", rotated.secretReference());
    assertEquals(2, rotated.keyVersion());
    assertEquals(2, rotated.version());

    // Stale CAS conflict
    BusinessException conflict = assertThrows(
        BusinessException.class, () -> repo.updateWithVersion(rotated, 1));
    assertEquals(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT.code(), conflict.error().code());

    // Wrong tenant update rejected with CREDENTIAL_NOT_FOUND
    CredentialMetadata spoofed = new CredentialMetadata(
        201L, 20L, "alipay-pay", "primary-key", "vault://tenants/20/hack",
        3, CredentialStatus.REVOKED, EXP, T2, "spoof", 3);
    BusinessException notFound = assertThrows(
        BusinessException.class, () -> repo.updateWithVersion(spoofed, 2));
    assertEquals(IntegrationErrorCodes.CREDENTIAL_NOT_FOUND.code(), notFound.error().code());

    // Revoke persists revokeReason cleanly
    rotated.revoke("compromised", T2);
    repo.updateWithVersion(rotated, 2);
    CredentialMetadata revoked = repo.findById(10L, 201L).orElseThrow();
    assertEquals(CredentialStatus.REVOKED, revoked.status());
    assertEquals("compromised", revoked.revokeReason());
    assertEquals(3, revoked.version());
  }

  @Test
  void webhookEndpointRepositorySupportsCrudCasConflictAndTenantIsolation() {
    MyBatisWebhookEndpointRepository repo = new MyBatisWebhookEndpointRepository(sqlSessionFactory);

    WebhookEndpoint t10Webhook = new WebhookEndpoint(
        301L, 10L, "alipay-pay", "/callbacks/alipay/notify",
        "k8s-secret://alop/tenant-10/alipay-webhook", true, 0, T0);
    repo.save(t10Webhook);

    // Same callback_path allowed in another tenant
    WebhookEndpoint t20Webhook = new WebhookEndpoint(
        302L, 20L, "alipay-pay", "/callbacks/alipay/notify",
        "env://ALOP_T20_ALIPAY_WEBHOOK_REF", true, 0, T0);
    repo.save(t20Webhook);

    // Tenant isolation on reads
    assertTrue(repo.findById(10L, 301L).isPresent());
    assertTrue(repo.findById(20L, 301L).isEmpty());
    assertEquals(301L, repo.findByPath(10L, "/callbacks/alipay/notify").orElseThrow().id());
    assertEquals(302L, repo.findByPath(20L, "/callbacks/alipay/notify").orElseThrow().id());
    assertTrue(repo.findByPath(30L, "/callbacks/alipay/notify").isEmpty());
    assertEquals(1, repo.findByProviderCode(10L, "alipay-pay").size());
    assertEquals(1, repo.findByProviderCode(20L, "alipay-pay").size());

    // Optimistic CAS disable (0 -> 1)
    WebhookEndpoint loaded = repo.findById(10L, 301L).orElseThrow();
    assertTrue(loaded.enabled());
    loaded.disable(T1);
    repo.updateWithVersion(loaded, 0);

    WebhookEndpoint disabled = repo.findById(10L, 301L).orElseThrow();
    assertFalse(disabled.enabled());
    assertEquals(1, disabled.version());
    assertEquals(T1, disabled.updatedAt());

    // Rotate signing secret reference (1 -> 2)
    disabled.rotateSigningSecretReference("vault://tenants/10/alipay-webhook/v2", T2);
    repo.updateWithVersion(disabled, 1);

    WebhookEndpoint rotated = repo.findById(10L, 301L).orElseThrow();
    assertEquals("vault://tenants/10/alipay-webhook/v2", rotated.signingSecretReference());
    assertEquals(2, rotated.version());

    // Stale CAS conflict
    BusinessException conflict = assertThrows(
        BusinessException.class, () -> repo.updateWithVersion(rotated, 1));
    assertEquals(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT.code(), conflict.error().code());

    // Wrong tenant update rejected with WEBHOOK_NOT_FOUND
    WebhookEndpoint spoofed = new WebhookEndpoint(
        301L, 20L, "alipay-pay", "/callbacks/alipay/notify",
        "env://HIJACKED", true, 3, T2);
    BusinessException notFound = assertThrows(
        BusinessException.class, () -> repo.updateWithVersion(spoofed, 2));
    assertEquals(IntegrationErrorCodes.WEBHOOK_NOT_FOUND.code(), notFound.error().code());

    // Tenant 10 state intact
    WebhookEndpoint intact = repo.findById(10L, 301L).orElseThrow();
    assertFalse(intact.enabled());
    assertEquals("vault://tenants/10/alipay-webhook/v2", intact.signingSecretReference());
    assertEquals(2, intact.version());
  }

  private static Path locateRepoRoot() {
    Path current = Path.of("").toAbsolutePath().normalize();
    while (current != null) {
      if (Files.isRegularFile(current.resolve("spec/alop-v7.0/03-database/flyway/integration/V1__init.sql"))) {
        return current;
      }
      current = current.getParent();
    }
    throw new IllegalStateException("Could not locate repository root containing spec/alop-v7.0/");
  }

  private static void executeSqlScript(JdbcDataSource ds, Path scriptPath) throws Exception {
    String sql = Files.readString(scriptPath, StandardCharsets.UTF_8);
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      for (String rawStatement : sql.split(";")) {
        String trimmed = rawStatement.strip();
        if (!trimmed.isEmpty() && !trimmed.lines().allMatch(l -> l.isBlank() || l.stripLeading().startsWith("--"))) {
          st.execute(trimmed);
        }
      }
    }
  }
}
