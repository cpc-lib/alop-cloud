package cc.ivera.alop.workflow.infrastructure.persistence.mapper;

import cc.ivera.alop.workflow.infrastructure.persistence.entity.TaskWithInstanceVersionRowEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowInstanceRowEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowTaskRowEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for workflow instances and approval tasks. */
public interface WorkflowApprovalMapper {

  int insertInstance(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("instanceId") String instanceId,
      @Param("processKey") String processKey,
      @Param("processVersion") int processVersion,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId,
      @Param("starterId") long starterId,
      @Param("variablesJson") String variablesJson,
      @Param("startedAt") LocalDateTime startedAt);

  int insertInitialTask(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("workflowInstanceId") long workflowInstanceId,
      @Param("createdAt") LocalDateTime createdAt);

  TaskWithInstanceVersionRowEntity findTaskWithInstanceVersion(
      @Param("taskId") long taskId,
      @Param("tenantId") long tenantId);

  int completeTaskCas(
      @Param("actorId") long actorId,
      @Param("decision") String decision,
      @Param("comment") String comment,
      @Param("completedAt") LocalDateTime completedAt,
      @Param("taskId") long taskId,
      @Param("tenantId") long tenantId,
      @Param("expectedVersion") int expectedVersion);

  int completeInstanceCas(
      @Param("decision") String decision,
      @Param("completedAt") LocalDateTime completedAt,
      @Param("instanceId") long instanceId,
      @Param("tenantId") long tenantId,
      @Param("expectedVersion") int expectedVersion);

  List<WorkflowTaskRowEntity> listPendingTasks(@Param("tenantId") long tenantId);

  WorkflowInstanceRowEntity findInstanceByBusiness(
      @Param("tenantId") long tenantId,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId);

  WorkflowInstanceRowEntity findInstanceById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);
}
