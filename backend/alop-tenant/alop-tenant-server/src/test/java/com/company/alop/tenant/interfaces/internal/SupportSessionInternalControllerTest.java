package com.company.alop.tenant.interfaces.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.tenant.infrastructure.persistence.repository.JdbcSupportSessionRepository;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class SupportSessionInternalControllerTest {

  @Test
  void persistsAndRevokesSupportSessionWithFailClosedTokenCheck() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:sup_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE support_session (id BIGINT PRIMARY KEY, platform_user_id BIGINT NOT NULL, tenant_id BIGINT NOT NULL, reason VARCHAR(512) NOT NULL, permissions_json VARCHAR(1024) NOT NULL, approved_by BIGINT NULL, start_time TIMESTAMP NOT NULL, expire_time TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL)");
    }

    Instant now = Instant.parse("2026-12-19T12:00:00Z");
    JdbcSupportSessionRepository repo = new JdbcSupportSessionRepository(ds, new AtomicLong(9000L)::incrementAndGet);
    var req = new SupportSessionInternalController.CreateRequest(
        42L, 10L, "ticket-1", "[\"support:read\"]", now.plusSeconds(3600));

    SupportSessionInternalController unconfigured = new SupportSessionInternalController(repo, "", Clock.fixed(now, ZoneOffset.UTC));
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unconfigured.create("t", req).getStatusCode());

    SupportSessionInternalController controller = new SupportSessionInternalController(repo, "tok-1", Clock.fixed(now, ZoneOffset.UTC));
    assertEquals(HttpStatus.FORBIDDEN, controller.create("wrong", req).getStatusCode());

    var created = controller.create("tok-1", req);
    assertEquals(HttpStatus.OK, created.getStatusCode());
    String sid = (String) created.getBody().get("sessionId");
    assertEquals("ACTIVE", created.getBody().get("status"));

    assertEquals(HttpStatus.OK, controller.revoke("tok-1", sid).getStatusCode());
    assertEquals(HttpStatus.CONFLICT, controller.revoke("tok-1", sid).getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.revoke("tok-1", "999999").getStatusCode());
  }
}
