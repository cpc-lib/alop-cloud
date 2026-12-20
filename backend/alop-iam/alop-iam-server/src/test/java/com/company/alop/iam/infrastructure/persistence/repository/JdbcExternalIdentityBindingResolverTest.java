package com.company.alop.iam.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class JdbcExternalIdentityBindingResolverTest {

  @Test
  void bindsResolvesAndRevokesExternalIdentityWithOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:extid_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    Path root = Path.of("").toAbsolutePath();
    while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
      root = root.getParent();
    }
    String ddl = Files.readString(root.resolve(
        "backend/alop-iam/alop-iam-server/src/main/resources/db/extensions/V100__iam_external_identity.sql"));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      for (String s : ddl.split(";")) {
        if (!s.trim().isEmpty()) {
          st.execute(s.trim());
        }
      }
    }

    AtomicLong ids = new AtomicLong(100L);
    var resolver = new JdbcExternalIdentityBindingResolver(
        ds, ids::incrementAndGet, Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC));

    assertEquals(Optional.empty(), resolver.findBoundUserId("WECHAT", "wx-app", "oid-1", null));
    resolver.bindIdentity("wechat", "wx-app", "oid-1", "uid-1", 42L);
    assertEquals(Optional.of(42L), resolver.findBoundUserId("WECHAT", "wx-app", "oid-1", "uid-1"));
    // Cross-app lookup must not match
    assertEquals(Optional.empty(), resolver.findBoundUserId("WECHAT", "wx-other", "oid-1", "uid-1"));
    // Stale CAS version fails revoke
    assertFalse(resolver.revokeBinding("WECHAT", "wx-app", "oid-1", 42L, 9));
    assertTrue(resolver.revokeBinding("WECHAT", "wx-app", "oid-1", 42L, 0));
    assertEquals(Optional.empty(), resolver.findBoundUserId("WECHAT", "wx-app", "oid-1", null));
  }
}
