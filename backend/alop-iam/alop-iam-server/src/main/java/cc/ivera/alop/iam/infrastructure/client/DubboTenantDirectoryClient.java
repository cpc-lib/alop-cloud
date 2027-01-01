package cc.ivera.alop.iam.infrastructure.client;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.iam.application.service.TenantDirectoryClient;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService.DirectoryBatchReply;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService.DirectoryBatchRequest;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService.DirectoryEntry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.apache.dubbo.rpc.RpcException;

/**
 * Fail-closed Dubbo 3 Triple client for {@code alop-tenant} internal directory batch-query.
 */
public class DubboTenantDirectoryClient implements TenantDirectoryClient {

  private final TenantInternalRpcService rpcService;

  public DubboTenantDirectoryClient(TenantInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public Map<Long, TenantDirectoryItem> batchQuery(List<Long> tenantIds) {
    if (tenantIds == null || tenantIds.isEmpty()) {
      return Map.of();
    }
    try {
      DirectoryBatchReply reply = rpcService.batchQueryDirectory(
          new DirectoryBatchRequest(new ArrayList<>(tenantIds)));
      if (reply == null || !reply.ok()) {
        int status = reply == null ? 503 : reply.httpStatus();
        if (status == 401 || status == 403) {
          throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
        }
        throw new IllegalStateException(
            "Tenant directory RPC batch-query failed with status " + status);
      }
      Map<Long, TenantDirectoryItem> result = new LinkedHashMap<>();
      if (reply.tenants() != null) {
        for (DirectoryEntry item : reply.tenants()) {
          if (item != null && item.tenantId() > 0) {
            result.put(
                item.tenantId(),
                new TenantDirectoryItem(
                    item.tenantId(), item.tenantCode(), item.tenantName(), item.status()));
          }
        }
      }
      return Map.copyOf(result);
    } catch (RpcException ex) {
      if (isAuthForbidden(ex)) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      throw new IllegalStateException("Tenant directory RPC batch-query unavailable", ex);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new IllegalStateException("Tenant directory RPC batch-query unavailable", ex);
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
