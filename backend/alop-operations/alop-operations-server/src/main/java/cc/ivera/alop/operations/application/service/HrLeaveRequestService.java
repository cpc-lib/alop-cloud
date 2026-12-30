package cc.ivera.alop.operations.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.operations.infrastructure.persistence.entity.HrLeaveRequestEntity;
import cc.ivera.alop.operations.infrastructure.persistence.mapper.HrLeaveRequestMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Employee leave request service backed by {@code hr_leave_request}.
 * Keeps HR business data inside {@code alop_operations} and routes approval tasks
 * through {@link WorkflowApprovalPort} ({@code hr-leave-approval}) using compact
 * routing variables ({@code amountLevel = SHORT | LONG}).
 */
public class HrLeaveRequestService {

  public static final ErrorDefinition NOT_FOUND = new ErrorDefinition(
      "HR_LEAVE_NOT_FOUND", 404, false, "Leave request not found");
  public static final ErrorDefinition SELF_APPROVAL_FORBIDDEN = new ErrorDefinition(
      "HR_LEAVE_SELF_APPROVAL_FORBIDDEN", 403, false, "Applicant cannot approve or reject their own leave request");
  public static final ErrorDefinition APPROVAL_PENDING = new ErrorDefinition(
      "HR_LEAVE_WORKFLOW_PENDING", 409, false, "Workflow hr-leave-approval must be APPROVED first");
  public static final ErrorDefinition INVALID_REQUEST = new ErrorDefinition(
      "HR_LEAVE_INVALID_REQUEST", 400, false, "Invalid leave request parameters");

  private static final Set<String> LEAVE_TYPES = Set.of("ANNUAL", "SICK", "PERSONAL", "COMPENSATORY", "OTHER");
  private static final BigDecimal LONG_LEAVE_THRESHOLD = new BigDecimal("3.0");
  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(37);

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private volatile WorkflowApprovalPort workflowApprovalPort = WorkflowApprovalPort.disabled();

  public record CreateLeaveCmd(
      String requestNo,
      String leaveType,
      Instant startTime,
      Instant endTime,
      BigDecimal days,
      String reason,
      Long attachmentFileId) {}

  public record LeaveRequestView(
      long id,
      long tenantId,
      String requestNo,
      long applicantUserId,
      String leaveType,
      LocalDateTime startTime,
      LocalDateTime endTime,
      BigDecimal days,
      String reason,
      Long attachmentFileId,
      String status,
      String workflowInstanceId,
      Long approverId,
      LocalDateTime approvedAt,
      String rejectReason,
      int version,
      LocalDateTime createdAt,
      LocalDateTime updatedAt) {}

  public HrLeaveRequestService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public HrLeaveRequestService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(HrLeaveRequestMapper.class),
        List.of("mapper/HrLeaveRequestMapper.xml")), idGenerator, clock);
  }

  public HrLeaveRequestService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public void setWorkflowApprovalPort(WorkflowApprovalPort port) {
    this.workflowApprovalPort = port == null ? WorkflowApprovalPort.disabled() : port;
  }

  public LeaveRequestView createDraft(long tenantId, long applicantUserId, CreateLeaveCmd cmd) {
    if (tenantId <= 0 || applicantUserId <= 0 || cmd == null
        || cmd.startTime() == null || cmd.endTime() == null || !cmd.endTime().isAfter(cmd.startTime())
        || cmd.days() == null || cmd.days().compareTo(BigDecimal.ZERO) <= 0
        || cmd.reason() == null || cmd.reason().isBlank()) {
      throw new BusinessException(INVALID_REQUEST);
    }
    String leaveType = cmd.leaveType() == null ? "" : cmd.leaveType().trim().toUpperCase(Locale.ROOT);
    if (!LEAVE_TYPES.contains(leaveType)) {
      throw new BusinessException(INVALID_REQUEST);
    }
    String requestNo = (cmd.requestNo() != null && !cmd.requestNo().isBlank())
        ? cmd.requestNo().trim()
        : "LV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      HrLeaveRequestMapper mapper = session.getMapper(HrLeaveRequestMapper.class);
      mapper.insert(id, tenantId, requestNo, applicantUserId, leaveType,
          toUtc(cmd.startTime()), toUtc(cmd.endTime()), cmd.days(), cmd.reason().trim(),
          cmd.attachmentFileId(), "DRAFT", now, now);
      return toView(mapper.findById(tenantId, id));
    }
  }

  public LeaveRequestView submitForApproval(
      long tenantId, long applicantUserId, long requestId, int expectedVersion) {
    LeaveRequestView current = getOrThrow(tenantId, requestId);
    if (current.applicantUserId() != applicantUserId) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    LocalDateTime now = toUtc(clock.instant());
    // 1. Advance local status DRAFT -> PENDING via optimistic CAS FIRST so concurrent submitters
    //    never launch duplicate workflow approval instances (P1-22).
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      HrLeaveRequestMapper mapper = session.getMapper(HrLeaveRequestMapper.class);
      if (mapper.submitCas(tenantId, requestId, expectedVersion, null, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
    String amountLevel = current.days().compareTo(LONG_LEAVE_THRESHOLD) > 0 ? "LONG" : "SHORT";
    if (workflowApprovalPort.isEnabled()) {
      String workflowInstanceId;
      try {
        var snap = workflowApprovalPort.startApproval(new WorkflowApprovalPort.StartApprovalRequest(
            tenantId, applicantUserId, "hr-leave-approval", 1, "HR_LEAVE", requestId,
            amountLevel, null, null));
        workflowInstanceId = snap.instanceId();
      } catch (RuntimeException ex) {
        try (SqlSession revertSession = sqlSessionFactory.openSession(true)) {
          revertSession.getMapper(HrLeaveRequestMapper.class)
              .revertSubmitToDraft(tenantId, requestId, expectedVersion + 1, toUtc(clock.instant()));
        } catch (RuntimeException revertEx) {
          ex.addSuppressed(revertEx);
        }
        throw ex;
      }
      if (workflowInstanceId != null && !workflowInstanceId.isBlank()) {
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
          session.getMapper(HrLeaveRequestMapper.class)
              .attachWorkflowInstanceId(tenantId, requestId, workflowInstanceId, toUtc(clock.instant()));
        }
      }
    }
    return getOrThrow(tenantId, requestId);
  }

  public LeaveRequestView approve(
      long tenantId, long approverUserId, long requestId, int expectedVersion) {
    LeaveRequestView current = getOrThrow(tenantId, requestId);
    if (current.applicantUserId() == approverUserId) {
      throw new BusinessException(SELF_APPROVAL_FORBIDDEN);
    }
    if (workflowApprovalPort.isEnabled()) {
      var approval = workflowApprovalPort.findApproval(tenantId, "HR_LEAVE", requestId);
      if (approval.isEmpty() || !approval.get().isApproved()) {
        throw new BusinessException(APPROVAL_PENDING);
      }
    }
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      HrLeaveRequestMapper mapper = session.getMapper(HrLeaveRequestMapper.class);
      if (mapper.approveCas(tenantId, requestId, expectedVersion, approverUserId, now, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return toView(mapper.findById(tenantId, requestId));
    }
  }

  public LeaveRequestView reject(
      long tenantId, long approverUserId, long requestId, int expectedVersion, String reason) {
    LeaveRequestView current = getOrThrow(tenantId, requestId);
    if (current.applicantUserId() == approverUserId) {
      throw new BusinessException(SELF_APPROVAL_FORBIDDEN);
    }
    String safeReason = (reason == null || reason.isBlank()) ? "Rejected by approver" : reason.trim();
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      HrLeaveRequestMapper mapper = session.getMapper(HrLeaveRequestMapper.class);
      if (mapper.rejectCas(tenantId, requestId, expectedVersion, approverUserId, safeReason, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return toView(mapper.findById(tenantId, requestId));
    }
  }

  public LeaveRequestView cancel(
      long tenantId, long applicantUserId, long requestId, int expectedVersion) {
    LeaveRequestView current = getOrThrow(tenantId, requestId);
    if (current.applicantUserId() != applicantUserId) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      HrLeaveRequestMapper mapper = session.getMapper(HrLeaveRequestMapper.class);
      if (mapper.cancelCas(tenantId, requestId, applicantUserId, expectedVersion, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return toView(mapper.findById(tenantId, requestId));
    }
  }

  public List<LeaveRequestView> listMyRequests(long tenantId, long applicantUserId, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(HrLeaveRequestMapper.class)
          .listByApplicant(tenantId, applicantUserId, safeLimit).stream()
          .map(HrLeaveRequestService::toView)
          .toList();
    }
  }

  public List<LeaveRequestView> listAllRequests(long tenantId, String status, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    String normStatus = (status == null || status.isBlank()) ? null : status.trim().toUpperCase(Locale.ROOT);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(HrLeaveRequestMapper.class)
          .listAll(tenantId, normStatus, safeLimit).stream()
          .map(HrLeaveRequestService::toView)
          .toList();
    }
  }

  private LeaveRequestView getOrThrow(long tenantId, long requestId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      HrLeaveRequestEntity e = session.getMapper(HrLeaveRequestMapper.class).findById(tenantId, requestId);
      if (e == null) {
        throw new BusinessException(NOT_FOUND);
      }
      return toView(e);
    }
  }

  private static LeaveRequestView toView(HrLeaveRequestEntity e) {
    return new LeaveRequestView(
        e.getId(), e.getTenantId(), e.getRequestNo(), e.getApplicantUserId(), e.getLeaveType(),
        e.getStartTime(), e.getEndTime(), e.getDays(), e.getReason(), e.getAttachmentFileId(),
        e.getStatus(), e.getWorkflowInstanceId(), e.getApproverId(), e.getApprovedAt(),
        e.getRejectReason(), e.getVersion() == null ? 0 : e.getVersion(),
        e.getCreatedAt(), e.getUpdatedAt());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
