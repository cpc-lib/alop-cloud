package cc.ivera.alop.framework.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Constant-time, fail-closed verifier for internal service-to-service {@code X-Internal-Token} headers.
 */
public final class InternalTokenVerifier {

  public static final String HEADER_NAME = "X-Internal-Token";

  public enum Result {
    ALLOWED,
    NOT_CONFIGURED,
    DENIED
  }

  private final String expectedToken;

  public InternalTokenVerifier(String expectedToken) {
    this.expectedToken = expectedToken == null ? "" : expectedToken.trim();
  }

  public boolean isConfigured() {
    return !expectedToken.isEmpty();
  }

  public Result verify(String presentedToken) {
    if (expectedToken.isEmpty()) {
      return Result.NOT_CONFIGURED;
    }
    if (presentedToken == null || presentedToken.isBlank()) {
      return InternalZoneGuardFilter.isCurrentRequestVerifiedFor(expectedToken)
          ? Result.ALLOWED
          : Result.DENIED;
    }
    boolean ok = MessageDigest.isEqual(
        expectedToken.getBytes(StandardCharsets.UTF_8),
        presentedToken.trim().getBytes(StandardCharsets.UTF_8));
    return ok ? Result.ALLOWED : Result.DENIED;
  }
}
