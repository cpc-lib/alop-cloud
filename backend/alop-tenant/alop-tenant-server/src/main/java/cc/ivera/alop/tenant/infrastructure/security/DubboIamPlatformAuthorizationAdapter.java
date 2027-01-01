package cc.ivera.alop.tenant.infrastructure.security;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService.PlatformAuthorizeReply;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService.PlatformAuthorizeRequest;
import cc.ivera.alop.tenant.application.error.TenantCreateErrors;
import cc.ivera.alop.tenant.application.security.PlatformActor;
import cc.ivera.alop.tenant.application.security.PlatformAuthorizationPort;
import java.util.Objects;
import org.apache.dubbo.rpc.RpcException;

/**
 * Fail-closed Dubbo 3 Triple adapter for {@code alop-iam} platform authorization.
 */
public final class DubboIamPlatformAuthorizationAdapter implements PlatformAuthorizationPort {

  private static final int MAX_BEARER_TOKEN_LENGTH = 8192;

  private final IamPlatformRpcService rpcService;

  public DubboIamPlatformAuthorizationAdapter(IamPlatformRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public PlatformActor authorize(String authorization, String permissionCode) {
    String bearer = requireBearerHeader(authorization);
    if (permissionCode == null || permissionCode.isBlank()) {
      throw new BusinessException(TenantCreateErrors.TENANT_INVALID_REQUEST);
    }
    try {
      PlatformAuthorizeReply reply = rpcService.authorizePlatform(
          new PlatformAuthorizeRequest(bearer, permissionCode));
      if (reply == null) {
        throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
      }
      if (!reply.ok()) {
        if (reply.httpStatus() == 401 || reply.httpStatus() == 403) {
          throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
      }
      if (reply.userId() <= 0 || !permissionCode.equals(reply.permissionCode())) {
        throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
      }
      return new PlatformActor(reply.userId());
    } catch (RpcException ex) {
      if (isAuthForbidden(ex)) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
    }
  }

  private static String requireBearerHeader(String authorization) {
    if (authorization == null || !authorization.startsWith("Bearer ")) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    String token = authorization.substring("Bearer ".length());
    if (token.isEmpty() || token.length() > MAX_BEARER_TOKEN_LENGTH) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    for (int i = 0; i < token.length(); i++) {
      char c = token.charAt(i);
      if (c < 0x21 || c > 0x7E) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
    }
    return authorization;
  }

  private static boolean isAuthForbidden(RpcException ex) {
    if (ex.isForbidden()) {
      return true;
    }
    String msg = ex.getMessage();
    return msg != null
        && (msg.contains("INTERNAL_TOKEN_REQUIRED") || msg.contains("INTERNAL_TENANT_REQUIRED"));
  }
}
