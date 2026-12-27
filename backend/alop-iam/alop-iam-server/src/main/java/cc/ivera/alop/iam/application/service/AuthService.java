package cc.ivera.alop.iam.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import java.net.URL;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Application service for frozen V1 IAM auth endpoints (/login, /logout, /me).
 */
public class AuthService {

  private static final String REQUIRED_ALG = "RS256";
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();
  private static final Duration DEFAULT_REFRESH_TTL = Duration.ofDays(7);

  public static final ErrorDefinition ACCOUNT_LOCKED =
      new ErrorDefinition("ACCOUNT_LOCKED", 429, true, "尝试次数过多，账号已临时锁定");
  public static final ErrorDefinition INVALID_REFRESH_TOKEN =
      new ErrorDefinition("INVALID_REFRESH_TOKEN", 401, false, "刷新令牌无效或已过期");

  private final AuthRepository authRepository;
  private final TenantDirectoryClient tenantDirectoryClient;
  private final JwtTokenIssuer tokenIssuer;
  private final JwtDecoder jwtDecoder;
  private final AuthSessionStore sessionStore;
  private final PasswordEncoder passwordEncoder;
  private final String dummyPasswordHash;
  private final String expectedIssuer;
  private final String expectedAudience;
  private final Duration accessTokenTtl;
  private final Clock clock;
  private final AuthRefreshTokenStore refreshTokenStore;
  private final LoginAttemptGuard loginAttemptGuard;
  private final Duration refreshTokenTtl;
  private final PasswordCredentialService credentialService;

  public AuthService(
      AuthRepository authRepository,
      TenantDirectoryClient tenantDirectoryClient,
      JwtTokenIssuer tokenIssuer,
      JwtDecoder jwtDecoder,
      AuthSessionStore sessionStore,
      String expectedIssuer,
      String expectedAudience,
      Duration accessTokenTtl,
      Clock clock) {
    this(authRepository, tenantDirectoryClient, tokenIssuer, jwtDecoder, sessionStore,
        new BCryptPasswordEncoder(), expectedIssuer, expectedAudience, accessTokenTtl, clock,
        null, null, DEFAULT_REFRESH_TTL);
  }

  public AuthService(
      AuthRepository authRepository,
      TenantDirectoryClient tenantDirectoryClient,
      JwtTokenIssuer tokenIssuer,
      JwtDecoder jwtDecoder,
      AuthSessionStore sessionStore,
      PasswordEncoder passwordEncoder,
      String expectedIssuer,
      String expectedAudience,
      Duration accessTokenTtl,
      Clock clock) {
    this(authRepository, tenantDirectoryClient, tokenIssuer, jwtDecoder, sessionStore,
        passwordEncoder, expectedIssuer, expectedAudience, accessTokenTtl, clock,
        null, null, DEFAULT_REFRESH_TTL);
  }

  public AuthService(
      AuthRepository authRepository,
      TenantDirectoryClient tenantDirectoryClient,
      JwtTokenIssuer tokenIssuer,
      JwtDecoder jwtDecoder,
      AuthSessionStore sessionStore,
      PasswordEncoder passwordEncoder,
      String expectedIssuer,
      String expectedAudience,
      Duration accessTokenTtl,
      Clock clock,
      AuthRefreshTokenStore refreshTokenStore,
      LoginAttemptGuard loginAttemptGuard,
      Duration refreshTokenTtl) {
    this(authRepository, tenantDirectoryClient, tokenIssuer, jwtDecoder, sessionStore,
        passwordEncoder, expectedIssuer, expectedAudience, accessTokenTtl, clock,
        refreshTokenStore, loginAttemptGuard, refreshTokenTtl, null);
  }

  public AuthService(
      AuthRepository authRepository,
      TenantDirectoryClient tenantDirectoryClient,
      JwtTokenIssuer tokenIssuer,
      JwtDecoder jwtDecoder,
      AuthSessionStore sessionStore,
      PasswordEncoder passwordEncoder,
      String expectedIssuer,
      String expectedAudience,
      Duration accessTokenTtl,
      Clock clock,
      AuthRefreshTokenStore refreshTokenStore,
      LoginAttemptGuard loginAttemptGuard,
      Duration refreshTokenTtl,
      PasswordCredentialService credentialService) {
    this.authRepository = Objects.requireNonNull(authRepository, "authRepository must not be null");
    this.tenantDirectoryClient = Objects.requireNonNull(tenantDirectoryClient, "tenantDirectoryClient must not be null");
    this.tokenIssuer = Objects.requireNonNull(tokenIssuer, "tokenIssuer must not be null");
    this.jwtDecoder = Objects.requireNonNull(jwtDecoder, "jwtDecoder must not be null");
    this.sessionStore = Objects.requireNonNull(sessionStore, "sessionStore must not be null");
    this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
    this.dummyPasswordHash = this.passwordEncoder.encode("alop-dummy-timing-shield-" + UUID.randomUUID());
    this.expectedIssuer = Objects.requireNonNull(expectedIssuer, "expectedIssuer must not be null");
    this.expectedAudience = Objects.requireNonNull(expectedAudience, "expectedAudience must not be null");
    this.accessTokenTtl = Objects.requireNonNull(accessTokenTtl, "accessTokenTtl must not be null");
    if (this.accessTokenTtl.compareTo(Duration.ofSeconds(60)) < 0
        || this.accessTokenTtl.compareTo(Duration.ofHours(24)) > 0) {
      throw new IllegalArgumentException("accessTokenTtl must be between 60s and 24h");
    }
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.refreshTokenStore = refreshTokenStore;
    this.loginAttemptGuard = loginAttemptGuard;
    this.refreshTokenTtl = refreshTokenTtl == null ? DEFAULT_REFRESH_TTL : refreshTokenTtl;
    this.credentialService = credentialService;
  }

  public record RoleView(long roleId, String roleCode, String roleName, String status) {
  }

  public record MembershipView(
      long tenantId,
      String tenantCode,
      String tenantName,
      String status,
      List<RoleView> roles,
      boolean isDefault
  ) {
  }

  public record LoginResult(
      String token,
      String tokenType,
      long expiresIn,
      String refreshToken,
      List<MembershipView> memberships
  ) {
  }

  public record CurrentUserResult(
      long userId,
      String username,
      String displayName,
      String email,
      String phone,
      String avatarUrl,
      List<String> permissions,
      List<MembershipView> memberships
  ) {
  }

  public LoginResult login(String account, String password, String requestedTenantCode) throws SQLException {
    if (account == null || account.isBlank() || account.length() > 128
        || password == null || password.isEmpty() || password.length() > 256) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    String normalizedAccount = account.trim();
    if (loginAttemptGuard != null && loginAttemptGuard.isLocked(normalizedAccount)) {
      throw new BusinessException(ACCOUNT_LOCKED);
    }
    Optional<AuthRepository.UserRecord> userOpt = authRepository.findUserByUsername(normalizedAccount);
    if (userOpt.isEmpty()) {
      passwordEncoder.matches(password, dummyPasswordHash);
      if (loginAttemptGuard != null) {
        loginAttemptGuard.recordFailure(normalizedAccount);
      }
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    AuthRepository.UserRecord user = userOpt.get();
    boolean validPassword = user.passwordHash() != null
        && user.passwordHash().startsWith("$2")
        && passwordEncoder.matches(password, user.passwordHash());
    if (!validPassword || !"ACTIVE".equals(user.status())) {
      if (loginAttemptGuard != null) {
        loginAttemptGuard.recordFailure(normalizedAccount);
      }
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    if (loginAttemptGuard != null) {
      loginAttemptGuard.clearFailures(normalizedAccount);
    }
    if (credentialService != null && credentialService.isExpired(user.userId())) {
      throw new BusinessException(PasswordCredentialService.PASSWORD_EXPIRED);
    }

    List<AuthRepository.MembershipRecord> memberships = authRepository.findActiveMembershipsByUserId(user.userId());
    if (memberships.isEmpty()) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    List<Long> tenantIds = memberships.stream().map(AuthRepository.MembershipRecord::tenantId).distinct().toList();
    Map<Long, TenantDirectoryItem> directory = tenantDirectoryClient.batchQuery(tenantIds);

    AuthRepository.MembershipRecord selected = selectMembership(memberships, directory, requestedTenantCode);
    return issueSessionForMembership(user, selected, memberships, directory);
  }

  /**
   * Issues a session for a verified external OAuth identity strictly bound to an active local user.
   * Never auto-provisions accounts or bypasses membership / tenant directory checks.
   */
  public LoginResult loginWithOAuthIdentity(
      MiniAppOAuthPort.VerifiedExternalIdentity identity, String requestedTenantCode) throws SQLException {
    if (identity == null || identity.openId() == null || identity.openId().isBlank()) {
      throw new BusinessException(MiniAppOAuthPort.OAUTH_CODE_INVALID);
    }
    if (identity.boundUserId() == null || identity.boundUserId() <= 0) {
      throw new BusinessException(MiniAppOAuthPort.OAUTH_USER_NOT_BOUND);
    }
    AuthRepository.UserRecord user = authRepository.findUserById(identity.boundUserId())
        .filter(u -> "ACTIVE".equals(u.status()))
        .orElseThrow(() -> new BusinessException(MiniAppOAuthPort.OAUTH_USER_NOT_BOUND));
    List<AuthRepository.MembershipRecord> memberships = authRepository.findActiveMembershipsByUserId(user.userId());
    if (memberships.isEmpty()) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    List<Long> tenantIds = memberships.stream().map(AuthRepository.MembershipRecord::tenantId).distinct().toList();
    Map<Long, TenantDirectoryItem> directory = tenantDirectoryClient.batchQuery(tenantIds);
    AuthRepository.MembershipRecord selected = selectMembership(memberships, directory, requestedTenantCode);
    return issueSessionForMembership(user, selected, memberships, directory);
  }

  public LoginResult switchTenant(String accessToken, long targetTenantId) throws SQLException {
    if (targetTenantId <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    ParsedToken parsed = decodeAndValidateToken(accessToken);
    Instant now = clock.instant();
    AuthSession currentSession = sessionStore.find(parsed.jti())
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED));
    if (currentSession.userId() != parsed.userId()
        || currentSession.tenantId() != parsed.tenantId()
        || currentSession.membershipId() != parsed.membershipId()
        || (currentSession.expiresAt() != null && !currentSession.expiresAt().isAfter(now))) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }

    AuthRepository.UserRecord user = authRepository.findUserById(parsed.userId())
        .filter(u -> "ACTIVE".equals(u.status()))
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    List<AuthRepository.MembershipRecord> memberships = authRepository.findActiveMembershipsByUserId(user.userId());
    AuthRepository.MembershipRecord target = memberships.stream()
        .filter(m -> m.tenantId() == targetTenantId)
        .findFirst()
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));

    List<Long> tenantIds = memberships.stream().map(AuthRepository.MembershipRecord::tenantId).distinct().toList();
    Map<Long, TenantDirectoryItem> directory = tenantDirectoryClient.batchQuery(tenantIds);
    TenantDirectoryItem targetDir = directory.get(targetTenantId);
    if (targetDir == null || !"ACTIVE".equals(targetDir.status())) {
      throw new BusinessException(CommonErrors.TENANT_DISABLED);
    }

    LoginResult result = issueSessionForMembership(user, target, memberships, directory);
    sessionStore.revoke(currentSession.sessionId());
    return result;
  }

  private LoginResult issueSessionForMembership(
      AuthRepository.UserRecord user,
      AuthRepository.MembershipRecord selected,
      List<AuthRepository.MembershipRecord> memberships,
      Map<Long, TenantDirectoryItem> directory) throws SQLException {
    List<MembershipView> views = buildMembershipViews(memberships, directory, selected.tenantId());
    List<String> permissions = authRepository.findEffectivePermissions(selected.tenantId(), selected.membershipId());
    boolean isTenantAdmin = views.stream()
        .filter(v -> v.tenantId() == selected.tenantId())
        .flatMap(v -> v.roles().stream())
        .anyMatch(r -> "TENANT_ADMIN".equals(r.roleCode()));
    Long primaryOrgId = selected.primaryOrgId();
    String dataScope = isTenantAdmin
        ? "ALL"
        : (primaryOrgId != null && primaryOrgId > 0 ? "ORG_AND_SUB" : "SELF");

    String sessionId = UUID.randomUUID().toString();
    JwtTokenIssuer.IssuedToken issued = tokenIssuer.issue(
        user.userId(), selected.tenantId(), selected.membershipId(), sessionId, accessTokenTtl,
        permissions, dataScope, primaryOrgId);
    sessionStore.save(
        new AuthSession(sessionId, user.userId(), selected.tenantId(), selected.membershipId(),
            issued.issuedAt(), issued.expiresAt()),
        accessTokenTtl);

    String refreshToken = null;
    if (refreshTokenStore != null) {
      refreshToken = generateOpaqueToken();
      Instant refreshExpiresAt = issued.issuedAt().plus(refreshTokenTtl);
      refreshTokenStore.save(
          AuthRefreshTokenStore.hashToken(refreshToken),
          new AuthRefreshTokenStore.RefreshSession(
              user.userId(), selected.tenantId(), selected.membershipId(),
              issued.issuedAt(), refreshExpiresAt),
          refreshTokenTtl);
    }

    return new LoginResult(issued.token(), "Bearer", issued.expiresInSeconds(), refreshToken, views);
  }

  public LoginResult refresh(String rawRefreshToken) throws SQLException {
    if (refreshTokenStore == null || rawRefreshToken == null || rawRefreshToken.isBlank()
        || rawRefreshToken.length() > 256) {
      throw new BusinessException(INVALID_REFRESH_TOKEN);
    }
    AuthRefreshTokenStore.RefreshSession stored =
        refreshTokenStore.consume(AuthRefreshTokenStore.hashToken(rawRefreshToken))
            .orElseThrow(() -> new BusinessException(INVALID_REFRESH_TOKEN));
    Instant now = clock.instant();
    if (stored.expiresAt() == null || !stored.expiresAt().isAfter(now)) {
      throw new BusinessException(INVALID_REFRESH_TOKEN);
    }
    AuthRepository.UserRecord user = authRepository.findUserById(stored.userId())
        .filter(u -> "ACTIVE".equals(u.status()))
        .orElseThrow(() -> new BusinessException(INVALID_REFRESH_TOKEN));
    if (credentialService != null && credentialService.isExpired(user.userId())) {
      throw new BusinessException(PasswordCredentialService.PASSWORD_EXPIRED);
    }
    List<AuthRepository.MembershipRecord> memberships = authRepository.findActiveMembershipsByUserId(user.userId());
    AuthRepository.MembershipRecord target = memberships.stream()
        .filter(m -> m.membershipId() == stored.membershipId() && m.tenantId() == stored.tenantId())
        .findFirst()
        .orElseThrow(() -> new BusinessException(INVALID_REFRESH_TOKEN));
    List<Long> tenantIds = memberships.stream().map(AuthRepository.MembershipRecord::tenantId).distinct().toList();
    Map<Long, TenantDirectoryItem> directory = tenantDirectoryClient.batchQuery(tenantIds);
    TenantDirectoryItem targetDir = directory.get(target.tenantId());
    if (targetDir == null || !"ACTIVE".equals(targetDir.status())) {
      throw new BusinessException(CommonErrors.TENANT_DISABLED);
    }
    return issueSessionForMembership(user, target, memberships, directory);
  }

  public void logout(String accessToken) {
    logout(accessToken, null);
  }

  public void logout(String accessToken, String optionalRefreshToken) {
    ParsedToken parsed = decodeAndValidateToken(accessToken);
    sessionStore.revoke(parsed.jti());
    if (refreshTokenStore != null && optionalRefreshToken != null && !optionalRefreshToken.isBlank()) {
      refreshTokenStore.revoke(AuthRefreshTokenStore.hashToken(optionalRefreshToken));
    }
  }

  private static String generateOpaqueToken() {
    byte[] raw = new byte[32];
    SECURE_RANDOM.nextBytes(raw);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
  }

  public CurrentUserResult currentUser(String accessToken) throws SQLException {
    ParsedToken parsed = decodeAndValidateToken(accessToken);
    Instant now = clock.instant();
    AuthSession session = sessionStore.find(parsed.jti())
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED));
    if (session.userId() != parsed.userId()
        || session.tenantId() != parsed.tenantId()
        || session.membershipId() != parsed.membershipId()
        || (session.expiresAt() != null && !session.expiresAt().isAfter(now))) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }

    AuthRepository.UserRecord user = authRepository.findUserById(parsed.userId())
        .filter(u -> "ACTIVE".equals(u.status()))
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));

    List<AuthRepository.MembershipRecord> memberships = authRepository.findActiveMembershipsByUserId(user.userId());
    AuthRepository.MembershipRecord activeMembership = memberships.stream()
        .filter(m -> m.membershipId() == parsed.membershipId() && m.tenantId() == parsed.tenantId())
        .findFirst()
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));

    List<Long> tenantIds = memberships.stream().map(AuthRepository.MembershipRecord::tenantId).distinct().toList();
    Map<Long, TenantDirectoryItem> directory = tenantDirectoryClient.batchQuery(tenantIds);
    List<MembershipView> views = buildMembershipViews(memberships, directory, activeMembership.tenantId());
    List<String> permissions = authRepository.findEffectivePermissions(
        activeMembership.tenantId(), activeMembership.membershipId());

    String displayName = (activeMembership.displayName() != null && !activeMembership.displayName().isBlank())
        ? activeMembership.displayName()
        : user.username();
    return new CurrentUserResult(
        user.userId(), user.username(), displayName, null, null, null, permissions, views);
  }

  private AuthRepository.MembershipRecord selectMembership(
      List<AuthRepository.MembershipRecord> memberships,
      Map<Long, TenantDirectoryItem> directory,
      String requestedTenantCode) {
    if (requestedTenantCode != null && !requestedTenantCode.isBlank()) {
      String code = requestedTenantCode.trim();
      for (AuthRepository.MembershipRecord m : memberships) {
        TenantDirectoryItem item = directory.get(m.tenantId());
        if (item != null && code.equals(item.tenantCode()) && "ACTIVE".equals(item.status())) {
          return m;
        }
      }
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    for (AuthRepository.MembershipRecord m : memberships) {
      TenantDirectoryItem item = directory.get(m.tenantId());
      if (item != null && "ACTIVE".equals(item.status())) {
        return m;
      }
    }
    throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
  }

  private List<MembershipView> buildMembershipViews(
      List<AuthRepository.MembershipRecord> memberships,
      Map<Long, TenantDirectoryItem> directory,
      long activeTenantId) throws SQLException {
    List<MembershipView> views = new ArrayList<>(memberships.size());
    for (AuthRepository.MembershipRecord m : memberships) {
      TenantDirectoryItem item = directory.get(m.tenantId());
      if (item == null) {
        continue;
      }
      List<RoleView> roles = authRepository.findActiveRolesByMembership(m.tenantId(), m.membershipId())
          .stream()
          .map(r -> new RoleView(r.roleId(), r.roleCode(), r.roleName(), r.status()))
          .toList();
      views.add(new MembershipView(
          m.tenantId(),
          item.tenantCode(),
          item.tenantName(),
          normalizeMembershipStatus(item.status()),
          roles,
          m.tenantId() == activeTenantId
      ));
    }
    if (views.isEmpty()) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    return List.copyOf(views);
  }

  private static String normalizeMembershipStatus(String tenantStatus) {
    if ("ACTIVE".equals(tenantStatus)) {
      return "ACTIVE";
    }
    if ("SUSPENDED".equals(tenantStatus)) {
      return "SUSPENDED";
    }
    return "DISABLED";
  }

  private record ParsedToken(long userId, long tenantId, long membershipId, String jti) {
  }

  private ParsedToken decodeAndValidateToken(String accessToken) {
    if (accessToken == null || accessToken.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    Jwt jwt;
    try {
      jwt = jwtDecoder.decode(accessToken);
    } catch (JwtException ex) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    if (jwt == null || !REQUIRED_ALG.equals(jwt.getHeaders().get("alg"))) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    Map<String, Object> claims = jwt.getClaims();
    if (claims == null) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    Object rawIssuer = claims.get("iss");
    if (!(rawIssuer instanceof String || rawIssuer instanceof URL)
        || !expectedIssuer.equals(rawIssuer.toString())) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    if (!hasExpectedAudience(claims.get("aud"), expectedAudience)) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    Instant now = clock.instant();
    Instant exp = claims.containsKey("exp")
        ? requiredInstant(claims.get("exp"))
        : jwt.getExpiresAt();
    if (exp == null || !exp.isAfter(now)) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    if (claims.containsKey("nbf")) {
      Instant notBefore = requiredInstant(claims.get("nbf"));
      if (notBefore.isAfter(now)) {
        throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
      }
    }
    if (claims.containsKey("iat")) {
      Instant issuedAt = requiredInstant(claims.get("iat"));
      if (issuedAt.isAfter(now)) {
        throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
      }
    }
    Object rawJti = claims.get("jti");
    if (!(rawJti instanceof String jti) || jti.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long userId = parsePositiveId(claims.get("sub"));
    long tenantId = parsePositiveId(claims.get("tenantId"));
    long membershipId = parsePositiveId(claims.get("membershipId"));
    return new ParsedToken(userId, tenantId, membershipId, jti);
  }

  private static Instant requiredInstant(Object rawClaim) {
    if (rawClaim instanceof Instant instant) {
      return instant;
    }
    throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
  }

  private static boolean hasExpectedAudience(Object rawAud, String expectedAudience) {
    if (rawAud instanceof String single) {
      return expectedAudience.equals(single);
    }
    if (rawAud instanceof Collection<?> list) {
      for (Object item : list) {
        if (item instanceof String text && expectedAudience.equals(text)) {
          return true;
        }
      }
    }
    return false;
  }

  private static long parsePositiveId(Object raw) {
    if (raw instanceof Long n && n > 0) {
      return n;
    }
    if (raw instanceof Integer n && n > 0) {
      return n.longValue();
    }
    if (raw instanceof String s && s.matches("[1-9][0-9]*")) {
      return Long.parseLong(s);
    }
    throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
  }
}
