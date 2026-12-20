package com.company.alop.iam.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.iam.application.service.AesGcmPrivateKeyCipher;
import com.company.alop.iam.application.service.IamSigningKeyService;
import com.company.alop.iam.application.service.PlatformAuthorizationDecision;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcIamSigningKeyRepository;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PlatformSigningKeyControllerTest {

  @Test
  void rotatesAndRetiresSigningKeyWithImmutableAuditTrail() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:iam_krot_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE iam_signing_key (kid VARCHAR(64) PRIMARY KEY, algorithm VARCHAR(16) NOT NULL, public_key_pem TEXT NOT NULL, private_key_ciphertext TEXT NOT NULL, status VARCHAR(16) NOT NULL, created_at TIMESTAMP NOT NULL, activated_at TIMESTAMP NULL, retired_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
    }

    byte[] masterKey = new byte[32];
    new SecureRandom().nextBytes(masterKey);
    IamSigningKeyService keyService = new IamSigningKeyService(
        new JdbcIamSigningKeyRepository(ds),
        new AesGcmPrivateKeyCipher(Base64.getEncoder().encodeToString(masterKey)));
    keyService.generateAndStoreActiveKey("k1");

    PlatformAuthorizationService auth = (token, perm) -> new PlatformAuthorizationDecision(77L, perm);
    JdbcAuditLogWriter writer = new JdbcAuditLogWriter(new AtomicLong(9000L)::incrementAndGet);

    StaticListableBeanFactory bf = new StaticListableBeanFactory();
    bf.addBean("auth", auth);
    bf.addBean("keys", keyService);
    bf.addBean("ds", (DataSource) ds);
    bf.addBean("audit", writer);

    PlatformSigningKeyController controller = new PlatformSigningKeyController(
        bf.getBeanProvider(PlatformAuthorizationService.class),
        bf.getBeanProvider(IamSigningKeyService.class),
        bf.getBeanProvider(DataSource.class),
        bf.getBeanProvider(JdbcAuditLogWriter.class));

    assertEquals(HttpStatus.UNAUTHORIZED, controller.rotate(null,
        new PlatformSigningKeyController.RotateKeyRequest("k2", "quarterly rotation"), "t0").getStatusCode());

    ResponseEntity<Map<String, Object>> rot = controller.rotate("Bearer ok",
        new PlatformSigningKeyController.RotateKeyRequest("k2", "quarterly rotation"), "t1");
    assertEquals(HttpStatus.OK, rot.getStatusCode());
    assertEquals("k2", ((Map<?, ?>) rot.getBody().get("data")).get("kid"));

    ResponseEntity<Map<String, Object>> ret = controller.retire("Bearer ok",
        new PlatformSigningKeyController.RetireKeyRequest("k1", "grace window ended"), "t2");
    assertEquals(HttpStatus.OK, ret.getStatusCode());

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(1) FROM audit_log WHERE business_type='SIGNING_KEY' AND operator_id=77")) {
      assertTrue(rs.next());
      assertEquals(2L, rs.getLong(1));
    }
  }
}
