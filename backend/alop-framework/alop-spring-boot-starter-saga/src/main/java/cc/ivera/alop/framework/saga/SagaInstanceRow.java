package cc.ivera.alop.framework.saga;

import java.sql.Timestamp;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * Strong-typed persistence row for {@code saga_instance}. Kept separate from {@link SagaInstance} so
 * the domain record never depends on JDBC types.
 */
public class SagaInstanceRow {

  private long id;
  private long tenantId;
  private String sagaType;
  private String sagaKey;
  private String status;
  private String payload;
  private int attemptCount;
  private String lastError;
  private Timestamp nextRetryAt;
  private Timestamp createdAt;
  private Timestamp updatedAt;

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

  public String getSagaType() {
    return sagaType;
  }

  public void setSagaType(String sagaType) {
    this.sagaType = sagaType;
  }

  public String getSagaKey() {
    return sagaKey;
  }

  public void setSagaKey(String sagaKey) {
    this.sagaKey = sagaKey;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public String getPayload() {
    return payload;
  }

  public void setPayload(String payload) {
    this.payload = payload;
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

  public Timestamp getNextRetryAt() {
    return nextRetryAt;
  }

  public void setNextRetryAt(Timestamp nextRetryAt) {
    this.nextRetryAt = nextRetryAt;
  }

  public Timestamp getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Timestamp createdAt) {
    this.createdAt = createdAt;
  }

  public Timestamp getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(Timestamp updatedAt) {
    this.updatedAt = updatedAt;
  }
}
