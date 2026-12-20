package com.company.alop.iam.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcAuthRepository;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcPasswordCredentialRepository;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordCredentialServiceTest {

  @Test
  void enforcesExpiryPreventsReuseLocksOutFailuresAndWritesAuditTrail() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:pwdcred_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    Instant baseTime = Instant.parse("2026-09-01T00:00:00Z");
    Instant now = Instant.parse("2026-12-20T00:00:00Z"); // 110 days later
    PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    String oldHash = encoder.encode("OldPass!2026a");

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE platform_user (id BIGINT PRIMARY KEY, username VARCHAR(128) NOT NULL, password_hash VARCHAR(255) NOT NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE user_password_history (id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, password_hash VARCHAR(255) NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE user_credential_state (user_id BIGINT PRIMARY KEY, password_changed_at TIMESTAMP NOT NULL, must_change TINYINT NOT NULL DEFAULT 0, version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot VARCHAR(4000) NULL, after_snapshot VARCHAR(4000) NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO platform_user VALUES (101, 'alice', '" + oldHash + "', 'ACTIVE', TIMESTAMP '" + Timestamp.from(baseTime) + "')");
    }

    AtomicLong ids = new AtomicLong(500L);
    JdbcAuthRepository authRepo = new JdbcAuthRepository(ds);
    JdbcPasswordCredentialRepository credRepo =
        new JdbcPasswordCredentialRepository(ds, ids::incrementAndGet, new JdbcAuditLogWriter(ids::incrementAndGet));
    InMemoryAttemptGuard guard = new InMemoryAttemptGuard(2);
    PasswordCredentialService svc = new PasswordCredentialService(
        authRepo, credRepo, encoder, guard, Clock.fixed(now, ZoneOffset.UTC), 3, Duration.ofDays(90));

    // 1. User created 110 days ago exceeds 90-day max age
    assertTrue(svc.isExpired(101L));

    // 2. Weak password rejected
    BusinessException weak = assertThrows(BusinessException.class,
        () -> svc.changePassword("alice", "OldPass!2026a", "short1"));
    assertEquals("WEAK_PASSWORD", weak.error().code());

    // 3. Reusing current password rejected
    BusinessException reuseCurrent = assertThrows(BusinessException.class,
        () -> svc.changePassword("alice", "OldPass!2026a", "OldPass!2026a"));
    assertEquals("PASSWORD_REUSED", reuseCurrent.error().code());

    // 4. First valid rotation succeeds, clears expiry, records history & audit
    svc.changePassword("alice", "OldPass!2026a", "NewPass!2026b");
    assertFalse(svc.isExpired(101L));

    // 5. Reusing previous password from history is rejected
    BusinessException reuseHistory = assertThrows(BusinessException.class,
        () -> svc.changePassword("alice", "NewPass!2026b", "OldPass!2026a"));
    assertEquals("PASSWORD_REUSED", reuseHistory.error().code());

    // 6. Forced must_change overrides fresh password_changed_at
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("UPDATE user_credential_state SET must_change = 1 WHERE user_id = 101");
    }
    assertTrue(svc.isExpired(101L));

    // 7. Second rotation clears must_change
    svc.changePassword("alice", "NewPass!2026b", "ThirdPass!2026c");
    assertFalse(svc.isExpired(101L));

    // Verify 2 history entries and 2 audit entries
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM user_password_history WHERE user_id = 101")) {
        rs.next();
        assertEquals(2, rs.getInt(1));
      }
      try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM audit_log WHERE business_type = 'IAM_CREDENTIAL' AND action = 'PASSWORD_CHANGE'")) {
        rs.next();
        assertEquals(2, rs.getInt(1));
      }
    }

    // 8. Brute-force guard locks out after repeated wrong currentPassword
    assertThrows(BusinessException.class, () -> svc.changePassword("alice", "WrongPass!1", "FourthPass!2026d"));
    assertThrows(BusinessException.class, () -> svc.changePassword("alice", "WrongPass!2", "FourthPass!2026d"));
    BusinessException locked = assertThrows(BusinessException.class,
        () -> svc.changePassword("alice", "ThirdPass!2026c", "FourthPass!2026d"));
    assertEquals("ACCOUNT_LOCKED", locked.error().code());
  }

  private static final class InMemoryAttemptGuard implements LoginAttemptGuard {
    private final int maxAttempts;
    private final Map<String, Integer> counts = new HashMap<>();

    InMemoryAttemptGuard(int maxAttempts) {
      this.maxAttempts = maxAttempts;
    }

    @Override
    public boolean isLocked(String accountKey) {
      return counts.getOrDefault(accountKey, 0) >= maxAttempts;
    }

    @Override
    public void recordFailure(String accountKey) {
      counts.merge(accountKey, 1, Integer::sum);
    }

    @Override
    public void clearFailures(String accountKey) {
      counts.remove(accountKey);
    }
  }
}
