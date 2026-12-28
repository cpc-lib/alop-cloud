package cc.ivera.alop.operations.infrastructure.persistence.entity;

/** Strongly-typed projection of {@code operation_work_order} billing reference fields. */
public class WorkOrderBillingRefRowEntity {
  private Long id;
  private String workOrderNo;
  private Long customerId;
  private Long agreementId;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getWorkOrderNo() { return workOrderNo; }
  public void setWorkOrderNo(String workOrderNo) { this.workOrderNo = workOrderNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
}
