package cc.ivera.alop.workflow.api.client;

import cc.ivera.alop.workflow.api.dto.CompleteTaskRequest;
import cc.ivera.alop.workflow.api.dto.StartWorkflowRequest;
import cc.ivera.alop.workflow.api.dto.WorkflowInstanceDto;
import cc.ivera.alop.workflow.api.dto.WorkflowStartResultDto;
import cc.ivera.alop.workflow.api.dto.WorkflowTaskDto;
import java.util.List;
import java.util.Optional;

/** Service contract for cross-domain collaboration with {@code alop-workflow}. */
public interface WorkflowClient {

    WorkflowStartResultDto startProcess(long tenantId, long starterId, StartWorkflowRequest request);

    WorkflowInstanceDto completeTask(long tenantId, long actorId, CompleteTaskRequest request);

    List<WorkflowTaskDto> listPendingTasks(long tenantId);

    Optional<WorkflowInstanceDto> findInstanceByBusiness(long tenantId, String businessType, long businessId);
}
