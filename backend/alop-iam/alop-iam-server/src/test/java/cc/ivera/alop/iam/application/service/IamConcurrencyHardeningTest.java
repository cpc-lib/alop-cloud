package cc.ivera.alop.iam.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcAuthRepository;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcIamSigningKeyRepository;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcTenantRbacRepository;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Concurrency regression tests for P1-2 (atomic signing key rotation leaving strictly 1 ACTIVE key)
 * and P2-4 (optimistic CAS on role updates when version is supplied).
 */
class IamConcurrencyHardeningTest {

  @Test
  void concurrentKeyRotationLeavesStrictlyOneActiveKey() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:iam_key_conc_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("""
          CREATE TABLE iam_signing_key (
            kid VARCHAR(64) PRIMARY KEY,
            algorithm VARCHAR(16) NOT NULL,
            public_key_pem TEXT NOT NULL,
            private_key_ciphertext TEXT NOT NULL,
            status VARCHAR(32) NOT NULL,
            created_at TIMESTAMP NOT NULL,
            activated_at TIMESTAMP NULL,
            retired_at TIMESTAMP NULL,
            version INT NOT NULL DEFAULT 0
          )
          """);
    }
    byte[] rawKey = new byte[32];
    for (int i = 0; i < 32; i++) {
      rawKey[i] = (byte) (i + 1);
    }
    String masterKey = Base64.getEncoder().encodeToString(rawKey);
    IamSigningKeyService svc = new IamSigningKeyService(
        new JdbcIamSigningKeyRepository(ds), new AesGcmPrivateKeyCipher(masterKey));
    svc.generateAndStoreActiveKey("k-initial");

    int threads = 6;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    AtomicInteger winners = new AtomicInteger();
    AtomicInteger conflicts = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      final String kid = "k-rot-" + i;
      futures.add(pool.submit(() -> {
        try {
          start.await();
          svc.rotateActiveKey(kid);
          winners.incrementAndGet();
        } catch (IllegalStateException ex) {
          conflicts.incrementAndGet();
        } catch (Exception ex) {
          throw new RuntimeException(ex);
        }
      }));
    }
    start.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(1, winners.get(), "Exactly one concurrent rotation should succeed");
    assertEquals(threads - 1, conflicts.get());
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM iam_signing_key WHERE status = 'ACTIVE'")) {
      rs.next();
      assertEquals(1, rs.getInt(1), "Must NEVER leave dual ACTIVE keys after CAS rollback");
    }
  }

  @Test
  void updateRoleWithVersionEnforcesOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:iam_role_cas_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE platform_user (id BIGINT PRIMARY KEY, username VARCHAR(128) NOT NULL, password_hash VARCHAR(255) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE tenant_user_membership (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, user_id BIGINT NOT NULL, display_name VARCHAR(128), primary_org_id BIGINT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE role (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, role_code VARCHAR(64) NOT NULL, role_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, risk_level INT NOT NULL DEFAULT 1, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE permission (id BIGINT PRIMARY KEY, permission_code VARCHAR(128) NOT NULL, permission_name VARCHAR(128) NOT NULL, module_code VARCHAR(64) NOT NULL)");
      st.execute("CREATE TABLE role_permission (role_id BIGINT NOT NULL, permission_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE user_role (tenant_id BIGINT NOT NULL, membership_id BIGINT NOT NULL, role_id BIGINT NOT NULL)");
      st.execute("INSERT INTO platform_user VALUES (1, 'admin', '$2a$10$dummy', 'ACTIVE')");
      st.execute("INSERT INTO tenant_user_membership VALUES (10, 100, 1, 'Admin', NULL, 'ACTIVE', 0)");
      st.execute("INSERT INTO role VALUES (20, 100, 'TENANT_ADMIN', 'Admin Role', 'ACTIVE', 1, 0)");
      st.execute("INSERT INTO permission VALUES (7, 'iam:role:update', 'RoleUpdate', 'iam')");
      st.execute("INSERT INTO role_permission VALUES (20, 7)");
      st.execute("INSERT INTO user_role VALUES (100, 10, 20)");
    }
    TenantRbacService svc = new TenantRbacService(
        new JdbcTenantRbacRepository(ds), new JdbcAuthRepository(ds),
        new BCryptPasswordEncoder(4), new AtomicLong(1000L)::incrementAndGet, ds, null);
    TenantContext actor = new TenantContext(100L, 10L, 1L);

    svc.updateRole(actor, 20L, "Admin v1", "ACTIVE", null, 0);
    BusinessException conflict = assertThrows(BusinessException.class,
        () -> svc.updateRole(actor, 20L, "Stale overwrite", "ACTIVE", null, 0));
    assertEquals(409, conflict.error().httpStatus());
  }
}
