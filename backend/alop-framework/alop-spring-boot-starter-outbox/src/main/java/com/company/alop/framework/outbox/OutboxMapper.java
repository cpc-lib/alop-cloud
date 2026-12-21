package com.company.alop.framework.outbox;

import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for the frozen {@code mq_outbox} and {@code integration_task} tables. */
public interface OutboxMapper {

  int insertOutbox(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("eventId") String eventId,
      @Param("aggregateType") String aggregateType,
      @Param("aggregateId") String aggregateId,
      @Param("aggregateVersion") long aggregateVersion,
      @Param("eventType") String eventType,
      @Param("eventVersion") String eventVersion,
      @Param("payloadJson") String payloadJson);

  List<OutboxClaimRow> selectClaimCandidates(@Param("limit") int limit);

  int claimOutbox(
      @Param("id") long id,
      @Param("claimToken") String claimToken,
      @Param("leaseSeconds") int leaseSeconds);

  int markPublished(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("claimToken") String claimToken);

  int scheduleRetry(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("claimToken") String claimToken,
      @Param("delaySeconds") int delaySeconds);

  int markDead(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("claimToken") String claimToken);

  int insertFailureTask(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("eventId") String eventId,
      @Param("retryCount") int retryCount,
      @Param("errorCode") String errorCode,
      @Param("message") String message);
}
