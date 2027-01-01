package cc.ivera.alop.tenant.interfaces.rpc;

import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService;
import cc.ivera.alop.tenant.application.error.TenantCreateErrors;
import cc.ivera.alop.tenant.application.error.TenantLifecycleErrors;
import cc.ivera.alop.tenant.application.port.TenantAdmissionRepository;
import cc.ivera.alop.tenant.application.port.TenantDirectoryRepository;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import cc.ivera.alop.tenant.infrastructure.persistence.repository.JdbcSupportSessionRepository;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.dubbo.config.annotation.DubboService;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Dubbo 3 Triple provider exposing Tenant Core directory batch queries, platform support-session
 * persistence/revocation, and live tenant admission checks.
 */
@DubboService(version = "1.0.0", group = "alop")
public class TenantInternalRpcServiceImpl implements TenantInternalRpcService {

  private static final int MAX_BATCH_SIZE = 100;

  private final TenantDirectoryRepository directoryRepository;
  private final JdbcSupportSessionRepository supportSessionRepository;
  private final TenantAdmissionRepository admissionRepository;
  private final Clock clock;

  @Autowired
  public TenantInternalRpcServiceImpl(
      TenantDirectoryRepository directoryRepository,
      JdbcSupportSessionRepository supportSessionRepository,
      TenantAdmissionRepository admissionRepository) {
    this(directoryRepository, supportSessionRepository, admissionRepository, Clock.systemUTC());
  }

  public TenantInternalRpcServiceImpl(
      TenantDirectoryRepository directoryRepository,
      JdbcSupportSessionRepository supportSessionRepository,
      TenantAdmissionRepository admissionRepository,
      Clock clock) {
    this.directoryRepository = Objects.requireNonNull(directoryRepository, "directoryRepository");
    this.supportSessionRepository = Objects.requireNonNull(supportSessionRepository, "supportSessionRepository");
    this.admissionRepository = Objects.requireNonNull(admissionRepository, "admissionRepository");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public DirectoryBatchReply batchQueryDirectory(DirectoryBatchRequest request) {
    if (request == null || request.tenantIds() == null || request.tenantIds().isEmpty()) {
      return DirectoryBatchReply.failure(400, TenantCreateErrors.TENANT_INVALID_REQUEST.code());
    }
    LinkedHashSet<Long> uniqueIds = new LinkedHashSet<>();
    for (Long id : request.tenantIds()) {
      if (id == null || id <= 0L) {
        return DirectoryBatchReply.failure(400, TenantCreateErrors.TENANT_INVALID_REQUEST.code());
      }
      uniqueIds.add(id);
      if (uniqueIds.size() > MAX_BATCH_SIZE) {
        return DirectoryBatchReply.failure(400, TenantCreateErrors.TENANT_INVALID_REQUEST.code());
      }
    }
    try {
      List<TenantDirectoryItem> items = directoryRepository.findByIds(new ArrayList<>(uniqueIds));
      List<DirectoryEntry> out = new ArrayList<>(items.size());
      for (TenantDirectoryItem item : items) {
        if (item != null) {
          out.add(new DirectoryEntry(
              item.tenantId(), item.tenantCode(), item.tenantName(), item.status()));
        }
      }
      return DirectoryBatchReply.success(out);
    } catch (SQLException | RuntimeException ex) {
      return DirectoryBatchReply.failure(503, TenantLifecycleErrors.TENANT_UNAVAILABLE.code());
    }
  }

  @Override
  public SupportSessionReply createSupportSession(CreateSupportSessionRequest req) {
    Instant now = clock.instant();
    if (req == null
        || req.platformUserId() <= 0
        || req.tenantId() <= 0
        || req.reason() == null
        || req.reason().isBlank()
        || req.expireTimeIso() == null
        || req.expireTimeIso().isBlank()) {
      return SupportSessionReply.failure(400, "INVALID_REQUEST");
    }
    Instant expireTime;
    try {
      expireTime = Instant.parse(req.expireTimeIso());
    } catch (RuntimeException ex) {
      return SupportSessionReply.failure(400, "INVALID_REQUEST");
    }
    if (!expireTime.isAfter(now)) {
      return SupportSessionReply.failure(400, "INVALID_REQUEST");
    }
    try {
      var saved = supportSessionRepository.create(
          req.platformUserId(),
          req.tenantId(),
          req.reason().trim(),
          req.permissionsJson(),
          now,
          expireTime);
      return SupportSessionReply.success(
          Long.toString(saved.id()),
          saved.tenantId(),
          saved.platformUserId(),
          saved.status(),
          saved.reason(),
          saved.permissionsJson(),
          saved.expireTime().toString(),
          saved.createdAt().toString());
    } catch (SQLException | RuntimeException ex) {
      return SupportSessionReply.failure(503, "TENANT_UNAVAILABLE");
    }
  }

  @Override
  public RevokeSupportSessionReply revokeSupportSession(String sessionId) {
    if (sessionId == null || !sessionId.matches("[1-9][0-9]*")) {
      return RevokeSupportSessionReply.failure(400, "INVALID_REQUEST");
    }
    long id = Long.parseLong(sessionId);
    try {
      boolean revoked = supportSessionRepository.revoke(id);
      if (!revoked) {
        return supportSessionRepository.findById(id).isEmpty()
            ? RevokeSupportSessionReply.notActiveOrMissing(404, "SUPPORT_SESSION_NOT_FOUND")
            : RevokeSupportSessionReply.notActiveOrMissing(409, "SUPPORT_SESSION_NOT_ACTIVE");
      }
      return RevokeSupportSessionReply.revokedOk();
    } catch (SQLException | RuntimeException ex) {
      return RevokeSupportSessionReply.failure(503, "TENANT_UNAVAILABLE");
    }
  }

  @Override
  public TenantAdmissionReply verifyAdmission(long tenantId) {
    if (tenantId <= 0) {
      return TenantAdmissionReply.rejected(tenantId, null, 400, "TENANT_INVALID_REQUEST");
    }
    try {
      Optional<TenantStatus> statusOpt = admissionRepository.findStatusById(tenantId);
      if (statusOpt.isEmpty()) {
        return TenantAdmissionReply.rejected(tenantId, null, 404, "TENANT_NOT_FOUND");
      }
      TenantStatus status = statusOpt.get();
      if (status != TenantStatus.ACTIVE) {
        return TenantAdmissionReply.rejected(tenantId, status.name(), 403, "TENANT_DISABLED");
      }
      return TenantAdmissionReply.admitted(tenantId, status.name());
    } catch (SQLException | RuntimeException ex) {
      return TenantAdmissionReply.rejected(tenantId, null, 503, "TENANT_UNAVAILABLE");
    }
  }
}
