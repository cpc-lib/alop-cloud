package cc.ivera.alop.framework.saga;

import java.sql.Timestamp;

/** Strong-typed persistence row for {@code saga_step}. */
public class SagaStepRow {

  private long id;
  private long tenantId;
  private long sagaId;
  private String stepName;
  private int stepSeq;
  private String status;
  private int attemptCount;
  private String lastError;
  private Timestamp executedAt;

  public long getId() {
    return id;
  }

  public void setId(long id) {
    this.id = id;
  }

  public long getTenantId() {
    return tenantId;
  }

  public void setTenantId(long tenantId) {
    this.tenantId = tenantId;
  }

  public long getSagaId() {
    return sagaId;
  }

  public void setSagaId(long sagaId) {
    this.sagaId = sagaId;
  }

  public String getStepName() {
    return stepName;
  }

  public void setStepName(String stepName) {
    this.stepName = stepName;
  }

  public int getStepSeq() {
    return stepSeq;
  }

  public void setStepSeq(int stepSeq) {
    this.stepSeq = stepSeq;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public int getAttemptCount() {
    return attemptCount;
  }

  public void setAttemptCount(int attemptCount) {
    this.attemptCount = attemptCount;
  }

  public String getLastError() {
    return lastError;
  }

  public void setLastError(String lastError) {
    this.lastError = lastError;
  }

  public Timestamp getExecutedAt() {
    return executedAt;
  }

  public void setExecutedAt(Timestamp executedAt) {
    this.executedAt = executedAt;
  }
}
