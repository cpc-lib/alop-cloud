package cc.ivera.alop.iam.interfaces.rpc;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService;
import cc.ivera.alop.iam.application.service.MembershipVerificationPort;
import cc.ivera.alop.iam.application.service.PlatformAuthorizationDecision;
import cc.ivera.alop.iam.application.service.PlatformAuthorizationService;
import java.sql.SQLException;
import org.apache.dubbo.config.annotation.DubboService;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Dubbo 3 Triple provider exposing IAM platform RBAC authorization and live membership
 * verification. Never logs or echoes bearer tokens.
 */
@DubboService(version = "1.0.0", group = "alop")
public class IamPlatformRpcServiceImpl implements IamPlatformRpcService {

  private static final int MAX_BEARER_TOKEN_LENGTH = 8192;
  private static final int MAX_PERMISSION_CODE_LENGTH = 128;

  private final ObjectProvider<PlatformAuthorizationService> platformAuthorizationProvider;
  private final ObjectProvider<MembershipVerificationPort> membershipVerificationProvider;

  public IamPlatformRpcServiceImpl(
      ObjectProvider<PlatformAuthorizationService> platformAuthorizationProvider,
      ObjectProvider<MembershipVerificationPort> membershipVerificationProvider) {
    this.platformAuthorizationProvider = platformAuthorizationProvider;
    this.membershipVerificationProvider = membershipVerificationProvider;
  }

  @Override
  public PlatformAuthorizeReply authorizePlatform(PlatformAuthorizeRequest request) {
    if (request == null) {
      return PlatformAuthorizeReply.denied(400, "TENANT_INVALID_REQUEST");
    }
    String token = extractBearerToken(request.authorizationHeader());
    if (token == null) {
      return PlatformAuthorizeReply.denied(401, "TENANT_CONTEXT_REQUIRED");
    }
    String perm = request.permissionCode();
    if (perm == null || perm.isBlank() || perm.length() > MAX_PERMISSION_CODE_LENGTH) {
      return PlatformAuthorizeReply.denied(400, "TENANT_INVALID_REQUEST");
    }
    PlatformAuthorizationService svc = platformAuthorizationProvider == null
        ? null : platformAuthorizationProvider.getIfAvailable();
    if (svc == null) {
      return PlatformAuthorizeReply.denied(503, "IAM_UNAVAILABLE");
    }
    try {
      PlatformAuthorizationDecision decision = svc.authorize(token, perm);
      return PlatformAuthorizeReply.allowed(decision.userId(), decision.permissionCode());
    } catch (BusinessException failure) {
      return PlatformAuthorizeReply.denied(failure.error().httpStatus(), failure.error().code());
    } catch (SQLException | RuntimeException failure) {
      return PlatformAuthorizeReply.denied(503, "IAM_UNAVAILABLE");
    }
  }

  @Override
  public MembershipVerifyReply verifyMembership(MembershipVerifyRequest request) {
    if (request == null) {
      return MembershipVerifyReply.denied(401, "TENANT_CONTEXT_REQUIRED");
    }
    String token = extractBearerToken(request.authorizationHeader());
    long selectedTenantId = request.selectedTenantId();
    if (token == null || selectedTenantId <= 0) {
      return MembershipVerifyReply.denied(401, "TENANT_CONTEXT_REQUIRED");
    }
    MembershipVerificationPort svc = membershipVerificationProvider == null
        ? null : membershipVerificationProvider.getIfAvailable();
    if (svc == null) {
      return MembershipVerifyReply.denied(503, "IAM_UNAVAILABLE");
    }
    try {
      TenantContext verified = svc.verify(token, selectedTenantId);
      return MembershipVerifyReply.allowed(
          verified.userId(), verified.tenantId(), verified.membershipId());
    } catch (BusinessException failure) {
      return MembershipVerifyReply.denied(failure.error().httpStatus(), failure.error().code());
    } catch (SQLException | RuntimeException failure) {
      return MembershipVerifyReply.denied(503, "IAM_UNAVAILABLE");
    }
  }

  private static String extractBearerToken(String authorization) {
    if (authorization == null || !authorization.startsWith("Bearer ")) {
      return null;
    }
    String token = authorization.substring("Bearer ".length());
    if (token.isEmpty() || token.length() > MAX_BEARER_TOKEN_LENGTH) {
      return null;
    }
    for (int i = 0; i < token.length(); i++) {
      char c = token.charAt(i);
      if (c < 0x21 || c > 0x7E) {
        return null;
      }
    }
    return token;
  }
}
