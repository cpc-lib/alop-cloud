package cc.ivera.alop.operations.infrastructure.persistence.mapper;

import cc.ivera.alop.operations.infrastructure.persistence.entity.HrLeaveRequestEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis XML mapper for {@code hr_leave_request} (zero untyped Map, optimistic CAS only). */
public interface HrLeaveRequestMapper {

  int insert(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("requestNo") String requestNo,
      @Param("applicantUserId") long applicantUserId,
      @Param("leaveType") String leaveType,
      @Param("startTime") LocalDateTime startTime,
      @Param("endTime") LocalDateTime endTime,
      @Param("days") BigDecimal days,
      @Param("reason") String reason,
      @Param("attachmentFileId") Long attachmentFileId,
      @Param("status") String status,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  HrLeaveRequestEntity findById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  List<HrLeaveRequestEntity> listByApplicant(
      @Param("tenantId") long tenantId,
      @Param("applicantUserId") long applicantUserId,
      @Param("limit") int limit);

  List<HrLeaveRequestEntity> listAll(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("limit") int limit);

  int submitCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("workflowInstanceId") String workflowInstanceId,
      @Param("updatedAt") LocalDateTime updatedAt);

  int attachWorkflowInstanceId(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("workflowInstanceId") String workflowInstanceId,
      @Param("updatedAt") LocalDateTime updatedAt);

  int revertSubmitToDraft(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int approveCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("approverId") long approverId,
      @Param("approvedAt") LocalDateTime approvedAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int rejectCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("approverId") long approverId,
      @Param("rejectReason") String rejectReason,
      @Param("updatedAt") LocalDateTime updatedAt);

  int cancelCas(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("applicantUserId") long applicantUserId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);
}
