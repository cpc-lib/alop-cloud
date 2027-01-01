package cc.ivera.alop.tenant.api.rpc;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Dubbo 3 Triple internal RPC contract exposed by {@code alop-tenant} (:20800) for cross-tenant
 * directory batch queries, platform support session persistence/revocation, and live tenant
 * admission verification.
 *
 * <p>{@link #batchQueryDirectory}, {@link #createSupportSession}, and {@link #revokeSupportSession}
 * are cross-tenant / platform-scoped and exempt only from the single {@code x-tenant-id}
 * attachment requirement; strong {@code x-internal-token} verification remains mandatory.
 */
public interface TenantInternalRpcService {

  DirectoryBatchReply batchQueryDirectory(DirectoryBatchRequest request);

  SupportSessionReply createSupportSession(CreateSupportSessionRequest request);

  RevokeSupportSessionReply revokeSupportSession(String sessionId);

  TenantAdmissionReply verifyAdmission(long tenantId);

  record DirectoryBatchRequest(List<Long> tenantIds) implements Serializable {
    public DirectoryBatchRequest {
      tenantIds = tenantIds == null ? new ArrayList<>() : new ArrayList<>(tenantIds);
    }
  }

  record DirectoryEntry(
      long tenantId,
      String tenantCode,
      String tenantName,
      String status) implements Serializable {}

  record DirectoryBatchReply(
      boolean ok,
      List<DirectoryEntry> tenants,
      int httpStatus,
      String errorCode) implements Serializable {

    public DirectoryBatchReply {
      tenants = tenants == null ? new ArrayList<>() : new ArrayList<>(tenants);
    }

    public static DirectoryBatchReply success(List<DirectoryEntry> tenants) {
      return new DirectoryBatchReply(true, tenants, 200, null);
    }

    public static DirectoryBatchReply failure(int httpStatus, String errorCode) {
      return new DirectoryBatchReply(false, new ArrayList<>(), httpStatus, errorCode);
    }
  }

  record CreateSupportSessionRequest(
      long platformUserId,
      long tenantId,
      String reason,
      String permissionsJson,
      String expireTimeIso) implements Serializable {}

  record SupportSessionReply(
      boolean ok,
      String sessionId,
      long tenantId,
      long platformUserId,
      String status,
      String reason,
      String permissionsJson,
      String expireTimeIso,
      String createdAtIso,
      int httpStatus,
      String errorCode) implements Serializable {

    public static SupportSessionReply success(
        String sessionId,
        long tenantId,
        long platformUserId,
        String status,
        String reason,
        String permissionsJson,
        String expireTimeIso,
        String createdAtIso) {
      return new SupportSessionReply(
          true, sessionId, tenantId, platformUserId, status, reason,
          permissionsJson, expireTimeIso, createdAtIso, 200, null);
    }

    public static SupportSessionReply failure(int httpStatus, String errorCode) {
      return new SupportSessionReply(
          false, null, 0L, 0L, null, null, null, null, null, httpStatus, errorCode);
    }
  }

  record RevokeSupportSessionReply(
      boolean ok,
      boolean revoked,
      int httpStatus,
      String errorCode) implements Serializable {

    public static RevokeSupportSessionReply revokedOk() {
      return new RevokeSupportSessionReply(true, true, 200, null);
    }

    public static RevokeSupportSessionReply notActiveOrMissing(int httpStatus, String errorCode) {
      return new RevokeSupportSessionReply(true, false, httpStatus, errorCode);
    }

    public static RevokeSupportSessionReply failure(int httpStatus, String errorCode) {
      return new RevokeSupportSessionReply(false, false, httpStatus, errorCode);
    }
  }

  record TenantAdmissionReply(
      boolean ok,
      long tenantId,
      String status,
      boolean admitted,
      int httpStatus,
      String errorCode) implements Serializable {

    public static TenantAdmissionReply admitted(long tenantId, String status) {
      return new TenantAdmissionReply(true, tenantId, status, true, 200, null);
    }

    public static TenantAdmissionReply rejected(long tenantId, String status, int httpStatus, String errorCode) {
      return new TenantAdmissionReply(false, tenantId, status, false, httpStatus, errorCode);
    }
  }
}
