package cc.ivera.alop.iam.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.iam.application.service.AesGcmPrivateKeyCipher;
import cc.ivera.alop.iam.application.service.AuthService;
import cc.ivera.alop.iam.application.service.AuthSession;
import cc.ivera.alop.iam.application.service.AuthSessionStore;
import cc.ivera.alop.iam.application.service.IamSigningKeyService;
import cc.ivera.alop.iam.application.service.JwtTokenIssuer;
import cc.ivera.alop.iam.application.service.TenantDirectoryClient;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcAuthRepository;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcIamSigningKeyRepository;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

class AuthProfileV1ControllerTest {

  @Test
  void rejectsMissingBearerAndUpdatesDisplayNameWithOptimisticVersionIncrement() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:iam_prof_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    String hash = new BCryptPasswordEncoder().encode("Secret#2026");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE platform_user (id BIGINT PRIMARY KEY, username VARCHAR(128) NOT NULL, password_hash VARCHAR(255) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE tenant_user_membership (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, user_id BIGINT NOT NULL, display_name VARCHAR(128), primary_org_id BIGINT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE role (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, role_code VARCHAR(64) NOT NULL, role_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE permission (id BIGINT PRIMARY KEY, permission_code VARCHAR(128) NOT NULL, permission_name VARCHAR(128) NOT NULL, module_code VARCHAR(64) NOT NULL)");
      st.execute("CREATE TABLE role_permission (role_id BIGINT NOT NULL, permission_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE user_role (tenant_id BIGINT NOT NULL, membership_id BIGINT NOT NULL, role_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE iam_signing_key (kid VARCHAR(64) PRIMARY KEY, algorithm VARCHAR(16) NOT NULL, public_key_pem TEXT NOT NULL, private_key_ciphertext TEXT NOT NULL, status VARCHAR(16) NOT NULL, created_at TIMESTAMP NOT NULL, activated_at TIMESTAMP NULL, retired_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("INSERT INTO platform_user VALUES (1001, 'alice', '" + hash + "', 'ACTIVE')");
      st.execute("INSERT INTO tenant_user_membership (id, tenant_id, user_id, display_name, status, version) VALUES (5001, 2001, 1001, 'Alice Old', 'ACTIVE', 0)");
      st.execute("INSERT INTO role VALUES (3001, 2001, 'TENANT_ADMIN', 'Admin', 'ACTIVE')");
      st.execute("INSERT INTO permission VALUES (4001, 'iam:user:read', 'Read', 'iam')");
      st.execute("INSERT INTO role_permission VALUES (3001, 4001)");
      st.execute("INSERT INTO user_role VALUES (2001, 5001, 3001)");
    }

    byte[] masterKey = new byte[32];
    new SecureRandom().nextBytes(masterKey);
    IamSigningKeyService keyService = new IamSigningKeyService(
        new JdbcIamSigningKeyRepository(ds),
        new AesGcmPrivateKeyCipher(Base64.getEncoder().encodeToString(masterKey)));
    keyService.generateAndStoreActiveKey("k1");
    DefaultJWTProcessor<SecurityContext> proc = new DefaultJWTProcessor<>();
    proc.setJWSKeySelector(new JWSVerificationKeySelector<>(
        JWSAlgorithm.RS256, new ImmutableJWKSet<>(JWKSet.parse(keyService.exportPublicJwkSet()))));

    Map<String, AuthSession> sessions = new ConcurrentHashMap<>();
    AuthSessionStore store = new AuthSessionStore() {
      @Override public void save(AuthSession s, Duration ttl) { sessions.put(s.sessionId(), s); }
      @Override public Optional<AuthSession> find(String id) { return Optional.ofNullable(sessions.get(id)); }
      @Override public void revoke(String id) { sessions.remove(id); }
    };
    TenantDirectoryClient dir = ids -> Map.of(2001L, new TenantDirectoryItem(2001L, "acme", "Acme", "ACTIVE"));
    AuthService authService = new AuthService(
        new JdbcAuthRepository(ds), dir,
        new JwtTokenIssuer(keyService, "https://iam.alop.local", "alop-api", Clock.systemUTC()),
        new NimbusJwtDecoder(proc), store, "https://iam.alop.local", "alop-api",
        Duration.ofMinutes(30), Clock.systemUTC());

    StaticListableBeanFactory bf = new StaticListableBeanFactory();
    bf.addBean("authService", authService);
    bf.addBean("dataSource", ds);
    AuthProfileV1Controller controller = new AuthProfileV1Controller(
        bf.getBeanProvider(AuthService.class), bf.getBeanProvider(DataSource.class));

    assertEquals(HttpStatus.UNAUTHORIZED, controller.updateMyProfile(new HttpHeaders(), null, "t1").getStatusCode());

    AuthService.LoginResult login = authService.login("alice", "Secret#2026", "acme");
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(login.token());
    var ok = controller.updateMyProfile(
        headers, new AuthProfileV1Controller.UpdateProfileReq("Alice New", null, "13800138000", null), "t2");
    assertEquals(HttpStatus.OK, ok.getStatusCode());
    assertEquals("0", ok.getBody().code());

    try (Connection conn = ds.getConnection();
         ResultSet rs = conn.createStatement().executeQuery(
             "SELECT display_name, version FROM tenant_user_membership WHERE id = 5001")) {
      rs.next();
      assertEquals("Alice New", rs.getString("display_name"));
      assertEquals(1, rs.getInt("version"));
    }
  }
}
