package cc.ivera.alop.iam.api.rpc;

import java.io.Serializable;

/**
 * Dubbo 3 Triple internal RPC contract exposed by {@code alop-iam} (:20801) for platform RBAC
 * authorization and live tenant membership verification.
 *
 * <p>{@link #authorizePlatform(PlatformAuthorizeRequest)} is platform-scoped (no single
 * {@code x-tenant-id}) and exempt only from the tenant attachment check; strong
 * {@code x-internal-token} verification remains mandatory. Never logs or echoes bearer tokens.
 */
public interface IamPlatformRpcService {

  PlatformAuthorizeReply authorizePlatform(PlatformAuthorizeRequest request);

  MembershipVerifyReply verifyMembership(MembershipVerifyRequest request);

  record PlatformAuthorizeRequest(String authorizationHeader, String permissionCode)
      implements Serializable {}

  record PlatformAuthorizeReply(
      boolean ok,
      long userId,
      String permissionCode,
      int httpStatus,
      String errorCode) implements Serializable {

    public static PlatformAuthorizeReply allowed(long userId, String permissionCode) {
      return new PlatformAuthorizeReply(true, userId, permissionCode, 200, null);
    }

    public static PlatformAuthorizeReply denied(int httpStatus, String errorCode) {
      return new PlatformAuthorizeReply(false, 0L, null, httpStatus, errorCode);
    }
  }

  record MembershipVerifyRequest(String authorizationHeader, long selectedTenantId)
      implements Serializable {}

  record MembershipVerifyReply(
      boolean ok,
      long userId,
      long tenantId,
      long membershipId,
      int httpStatus,
      String errorCode) implements Serializable {

    public static MembershipVerifyReply allowed(long userId, long tenantId, long membershipId) {
      return new MembershipVerifyReply(true, userId, tenantId, membershipId, 200, null);
    }

    public static MembershipVerifyReply denied(int httpStatus, String errorCode) {
      return new MembershipVerifyReply(false, 0L, 0L, 0L, httpStatus, errorCode);
    }
  }
}
