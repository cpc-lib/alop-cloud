package cc.ivera.alop.iam.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.iam.application.service.AesGcmPrivateKeyCipher;
import cc.ivera.alop.iam.application.service.AuthService;
import cc.ivera.alop.iam.application.service.AuthSession;
import cc.ivera.alop.iam.application.service.AuthSessionStore;
import cc.ivera.alop.iam.application.service.IamSigningKeyService;
import cc.ivera.alop.iam.application.service.JwtTokenIssuer;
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
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

class AuthCookieModeTest {

  @Test
  void setsHttpOnlySessionAndCsrfCookiesAcceptsCookieAuthAndClearsOnLogout() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:iam_cookie_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    String hash = encoder.encode("Secret#2026");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE platform_user (id BIGINT PRIMARY KEY, username VARCHAR(128) NOT NULL, password_hash VARCHAR(255) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE tenant_user_membership (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, user_id BIGINT NOT NULL, display_name VARCHAR(128), primary_org_id BIGINT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE role (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, role_code VARCHAR(64) NOT NULL, role_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE permission (id BIGINT PRIMARY KEY, permission_code VARCHAR(128) NOT NULL, permission_name VARCHAR(128) NOT NULL, module_code VARCHAR(64) NOT NULL)");
      st.execute("CREATE TABLE role_permission (role_id BIGINT NOT NULL, permission_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE user_role (tenant_id BIGINT NOT NULL, membership_id BIGINT NOT NULL, role_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE iam_signing_key (kid VARCHAR(64) PRIMARY KEY, algorithm VARCHAR(16) NOT NULL, public_key_pem TEXT NOT NULL, private_key_ciphertext TEXT NOT NULL, status VARCHAR(16) NOT NULL, created_at TIMESTAMP NOT NULL, activated_at TIMESTAMP NULL, retired_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("INSERT INTO platform_user VALUES (1001, 'alice', '" + hash + "', 'ACTIVE')");
      st.execute("INSERT INTO tenant_user_membership (id, tenant_id, user_id, display_name, status) VALUES (5001, 2001, 1001, 'Alice', 'ACTIVE')");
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
    JWKSet jwkSet = JWKSet.parse(keyService.exportPublicJwkSet());
    DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
    processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, new ImmutableJWKSet<>(jwkSet)));
    NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
    Map<String, AuthSession> sessions = new ConcurrentHashMap<>();
    AuthSessionStore sessionStore = new AuthSessionStore() {
      @Override public void save(AuthSession s, Duration ttl) { sessions.put(s.sessionId(), s); }
      @Override public Optional<AuthSession> find(String id) { return Optional.ofNullable(sessions.get(id)); }
      @Override public void revoke(String id) { sessions.remove(id); }
    };
    AuthService authService = new AuthService(
        new JdbcAuthRepository(ds),
        ids -> Map.of(2001L, new TenantDirectoryItem(2001L, "acme", "Acme", "ACTIVE")),
        new JwtTokenIssuer(keyService, "https://iam.alop.internal", "alop-api", Clock.systemUTC()),
        decoder,
        sessionStore,
        encoder,
        "https://iam.alop.internal",
        "alop-api",
        Duration.ofMinutes(30),
        Clock.systemUTC());

    AuthV1Controller ctrl = new AuthV1Controller(authService, true, true);
    var loginResp = ctrl.login(new AuthV1Controller.LoginRequest("alice", "Secret#2026", null, null), "t-1");
    assertEquals(HttpStatus.OK, loginResp.getStatusCode());
    List<String> setCookies = loginResp.getHeaders().get(HttpHeaders.SET_COOKIE);
    assertNotNull(setCookies);
    assertEquals(2, setCookies.size());
    assertTrue(setCookies.stream().anyMatch(c -> c.startsWith("alop_session=") && c.contains("HttpOnly") && c.contains("Secure") && c.contains("SameSite=Strict")));
    assertTrue(setCookies.stream().anyMatch(c -> c.startsWith("alop_csrf=") && !c.contains("HttpOnly") && c.contains("SameSite=Strict")));

    String sessionPair = setCookies.stream().filter(c -> c.startsWith("alop_session=")).findFirst().orElseThrow().split(";")[0];
    HttpHeaders cookieHeaders = new HttpHeaders();
    cookieHeaders.add(HttpHeaders.COOKIE, sessionPair);
    assertEquals(HttpStatus.OK, ctrl.me(cookieHeaders, "t-2").getStatusCode());

    var logoutResp = ctrl.logout(cookieHeaders, null, "t-3");
    assertEquals(HttpStatus.OK, logoutResp.getStatusCode());
    assertTrue(logoutResp.getHeaders().get(HttpHeaders.SET_COOKIE).stream().allMatch(c -> c.contains("Max-Age=0")));
  }
}
