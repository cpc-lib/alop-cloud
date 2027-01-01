package cc.ivera.alop.iam.infrastructure.client;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.iam.application.service.SupportSessionStore;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService.CreateSupportSessionRequest;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService.RevokeSupportSessionReply;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService.SupportSessionReply;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Objects;
import org.apache.dubbo.rpc.RpcException;

/**
 * Fail-closed Dubbo 3 Triple client for {@code alop-tenant} support-session persistence.
 */
public class DubboTenantSupportSessionStore implements SupportSessionStore {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final ErrorDefinition TENANT_SUPPORT_UNAVAILABLE =
      new ErrorDefinition("TENANT_UNAVAILABLE", 503, true, "Tenant support session store unavailable");

  private final TenantInternalRpcService rpcService;

  public DubboTenantSupportSessionStore(TenantInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public StoredSupportSession create(
      long staffUserId, long tenantId, String reason, String scope, Instant expiresAt) {
    if (expiresAt == null) {
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    }
    try {
      String permissionsJson = (scope == null || scope.isBlank())
          ? "[]"
          : MAPPER.writeValueAsString(new String[] {scope.trim()});
      SupportSessionReply reply = rpcService.createSupportSession(
          new CreateSupportSessionRequest(
              staffUserId, tenantId, reason, permissionsJson, expiresAt.toString()));
      if (reply == null || !reply.ok()) {
        if (reply != null && (reply.httpStatus() == 401 || reply.httpStatus() == 403)) {
          throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
        }
        throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
      }
      return new StoredSupportSession(
          reply.sessionId(),
          reply.tenantId(),
          reply.platformUserId(),
          reply.status() == null ? "ACTIVE" : reply.status(),
          reply.reason() == null ? reason : reply.reason(),
          scope,
          reply.expireTimeIso() == null ? expiresAt : Instant.parse(reply.expireTimeIso()),
          reply.createdAtIso() == null ? Instant.now() : Instant.parse(reply.createdAtIso()));
    } catch (RpcException ex) {
      if (isAuthForbidden(ex)) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    } catch (BusinessException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    }
  }

  @Override
  public boolean revoke(String sessionId) {
    if (sessionId == null || sessionId.isBlank()) {
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    }
    try {
      RevokeSupportSessionReply reply = rpcService.revokeSupportSession(sessionId.trim());
      if (reply == null) {
        throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
      }
      if (!reply.ok()) {
        if (reply.httpStatus() == 401 || reply.httpStatus() == 403) {
          throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
        }
        throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
      }
      return reply.revoked();
    } catch (RpcException ex) {
      if (isAuthForbidden(ex)) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new BusinessException(TENANT_SUPPORT_UNAVAILABLE);
    }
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
