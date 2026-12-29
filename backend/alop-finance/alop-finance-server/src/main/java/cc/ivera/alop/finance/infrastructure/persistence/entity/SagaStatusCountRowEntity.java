package cc.ivera.alop.finance.infrastructure.persistence.entity;

/** Strongly typed row entity for aggregated {@code saga_instance} status counts. */
public class SagaStatusCountRowEntity {

  private String sagaType;
  private String status;
  private long sagaCount;

  public String getSagaType() {
    return sagaType;
  }

  public void setSagaType(String sagaType) {
    this.sagaType = sagaType;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public long getSagaCount() {
    return sagaCount;
  }

  public void setSagaCount(long sagaCount) {
    this.sagaCount = sagaCount;
  }
}
