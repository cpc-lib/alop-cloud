package cc.ivera.alop.workflow.infrastructure.persistence.entity;

/** MyBatis persistence projection for task + parent workflow instance version. */
public class TaskWithInstanceVersionRowEntity {
  private Long workflowInstanceId;
  private Integer instanceVersion;

  public TaskWithInstanceVersionRowEntity() {
  }

  public Long getWorkflowInstanceId() { return workflowInstanceId; }
  public void setWorkflowInstanceId(Long workflowInstanceId) { this.workflowInstanceId = workflowInstanceId; }
  public Integer getInstanceVersion() { return instanceVersion; }
  public void setInstanceVersion(Integer instanceVersion) { this.instanceVersion = instanceVersion; }
}
