package com.company.alop.workflow.infrastructure.persistence.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/**
 * MyBatis-Plus XML mapper for full workflow domain persistence:
 * {@code workflow_instance}, {@code workflow_task}, {@code workflow_process_definition},
 * and {@code workflow_approval_policy}.
 */
public interface WorkflowDomainMapper {

    // -------------------------------------------------------------------------
    // workflow_instance (BusinessProcessLink)
    // -------------------------------------------------------------------------

    int insertInstance(
            @Param("id") long id,
            @Param("tenantId") long tenantId,
            @Param("instanceId") String instanceId,
            @Param("processKey") String processKey,
            @Param("processVersion") int processVersion,
            @Param("businessType") String businessType,
            @Param("businessId") long businessId,
            @Param("starterId") long starterId,
            @Param("status") String status,
            @Param("variablesJson") String variablesJson,
            @Param("version") int version,
            @Param("startedAt") LocalDateTime startedAt,
            @Param("completedAt") LocalDateTime completedAt);

    int updateInstanceCas(
            @Param("status") String status,
            @Param("completedAt") LocalDateTime completedAt,
            @Param("id") long id,
            @Param("tenantId") long tenantId,
            @Param("expectedVersion") int expectedVersion);

    Map<String, Object> findInstanceById(
            @Param("tenantId") long tenantId,
            @Param("id") long id);

    Map<String, Object> findInstanceByInstanceId(
            @Param("tenantId") long tenantId,
            @Param("instanceId") String instanceId);

    Map<String, Object> findInstanceByBusiness(
            @Param("tenantId") long tenantId,
            @Param("businessType") String businessType,
            @Param("businessId") long businessId);

    // -------------------------------------------------------------------------
    // workflow_task (TaskProjection)
    // -------------------------------------------------------------------------

    int insertTask(
            @Param("id") long id,
            @Param("tenantId") long tenantId,
            @Param("workflowInstanceId") long workflowInstanceId,
            @Param("taskKey") String taskKey,
            @Param("taskName") String taskName,
            @Param("assigneeRole") String assigneeRole,
            @Param("assigneeId") Long assigneeId,
            @Param("status") String status,
            @Param("decision") String decision,
            @Param("comment") String comment,
            @Param("version") int version,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("completedAt") LocalDateTime completedAt);

    int updateTaskCas(
            @Param("assigneeId") Long assigneeId,
            @Param("status") String status,
            @Param("decision") String decision,
            @Param("comment") String comment,
            @Param("completedAt") LocalDateTime completedAt,
            @Param("id") long id,
            @Param("tenantId") long tenantId,
            @Param("expectedVersion") int expectedVersion);

    Map<String, Object> findTaskById(
            @Param("tenantId") long tenantId,
            @Param("taskId") long taskId);

    List<Map<String, Object>> findTasksByFilter(
            @Param("tenantId") long tenantId,
            @Param("status") String status,
            @Param("assigneeRole") String assigneeRole,
            @Param("assigneeId") Long assigneeId,
            @Param("processKey") String processKey,
            @Param("businessType") String businessType,
            @Param("businessId") Long businessId);

    // -------------------------------------------------------------------------
    // workflow_process_definition (WorkflowProcessDefinition)
    // -------------------------------------------------------------------------

    int insertProcessDefinition(
            @Param("id") long id,
            @Param("tenantId") long tenantId,
            @Param("processKey") String processKey,
            @Param("version") int version,
            @Param("displayName") String displayName,
            @Param("bpmnResourcePath") String bpmnResourcePath,
            @Param("allowedBusinessTypesJson") String allowedBusinessTypesJson,
            @Param("active") boolean active);

    int updateProcessDefinition(
            @Param("tenantId") long tenantId,
            @Param("id") long id,
            @Param("displayName") String displayName,
            @Param("bpmnResourcePath") String bpmnResourcePath,
            @Param("allowedBusinessTypesJson") String allowedBusinessTypesJson,
            @Param("active") boolean active);

    Map<String, Object> findProcessDefinitionById(
            @Param("tenantId") long tenantId,
            @Param("id") long id);

    Map<String, Object> findLatestActiveProcessDefinition(
            @Param("tenantId") long tenantId,
            @Param("processKey") String processKey);

    Map<String, Object> findProcessDefinitionByKeyAndVersion(
            @Param("tenantId") long tenantId,
            @Param("processKey") String processKey,
            @Param("version") int version);

    // -------------------------------------------------------------------------
    // workflow_approval_policy (ApprovalPolicy)
    // -------------------------------------------------------------------------

    int insertApprovalPolicy(
            @Param("id") long id,
            @Param("tenantId") long tenantId,
            @Param("processKey") String processKey,
            @Param("version") int version,
            @Param("active") boolean active,
            @Param("rulesJson") String rulesJson);

    int updateApprovalPolicy(
            @Param("tenantId") long tenantId,
            @Param("id") long id,
            @Param("active") boolean active,
            @Param("rulesJson") String rulesJson);

    Map<String, Object> findApprovalPolicyById(
            @Param("tenantId") long tenantId,
            @Param("id") long id);

    Map<String, Object> findActiveApprovalPolicyByProcessKey(
            @Param("tenantId") long tenantId,
            @Param("processKey") String processKey);
}
