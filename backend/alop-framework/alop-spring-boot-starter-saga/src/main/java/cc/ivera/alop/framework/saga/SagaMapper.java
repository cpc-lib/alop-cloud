package cc.ivera.alop.framework.saga;

import java.sql.Timestamp;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * MyBatis-Plus XML mapper for {@code saga_instance} / {@code saga_step}.
 *
 * <p>No database clock or date arithmetic is used: every timestamp is supplied by the caller so the
 * kernel behaves identically on MySQL and H2.
 */
public interface SagaMapper {

  int insertInstance(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("sagaType") String sagaType,
      @Param("sagaKey") String sagaKey,
      @Param("status") String status,
      @Param("payload") String payload,
      @Param("claimToken") String claimToken,
      @Param("leaseUntil") Timestamp leaseUntil,
      @Param("now") Timestamp now);

  SagaInstanceRow selectByKey(
      @Param("tenantId") long tenantId,
      @Param("sagaType") String sagaType,
      @Param("sagaKey") String sagaKey);

  SagaInstanceRow selectByIdAndClaim(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("claimToken") String claimToken);

  List<SagaInstanceRow> selectDue(
      @Param("now") Timestamp now,
      @Param("limit") int limit);

  int claimById(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("claimToken") String claimToken,
      @Param("leaseUntil") Timestamp leaseUntil,
      @Param("now") Timestamp now);

  int claimForDirectDrive(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("claimToken") String claimToken,
      @Param("leaseUntil") Timestamp leaseUntil,
      @Param("now") Timestamp now,
      @Param("includeCompleted") boolean includeCompleted);

  int releaseClaim(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("claimToken") String claimToken);

  int transition(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expected") String expected,
      @Param("next") String next,
      @Param("attemptCount") int attemptCount,
      @Param("lastError") String lastError,
      @Param("nextRetryAt") Timestamp nextRetryAt,
      @Param("claimToken") String claimToken,
      @Param("now") Timestamp now);

  int updatePayload(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("payload") String payload,
      @Param("claimToken") String claimToken,
      @Param("now") Timestamp now);

  List<SagaStepRow> selectSteps(
      @Param("tenantId") long tenantId,
      @Param("sagaId") long sagaId);

  int updateStep(
      @Param("tenantId") long tenantId,
      @Param("sagaId") long sagaId,
      @Param("stepName") String stepName,
      @Param("status") String status,
      @Param("attemptCount") int attemptCount,
      @Param("lastError") String lastError,
      @Param("executedAt") Timestamp executedAt);

  int insertStep(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("sagaId") long sagaId,
      @Param("stepName") String stepName,
      @Param("stepSeq") int stepSeq,
      @Param("status") String status,
      @Param("attemptCount") int attemptCount,
      @Param("lastError") String lastError,
      @Param("executedAt") Timestamp executedAt);
}
