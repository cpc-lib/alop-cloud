package cc.ivera.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Strongly-typed MyBatis projection for {@code bill} rows. */
public class BillRowEntity {
  private Long id;
  private Long tenantId;
  private String billNo;
  private Long agreementId;
  private Long customerId;
  private BigDecimal payableAmount;
  private LocalDate dueDate;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getBillNo() { return billNo; }
  public void setBillNo(String billNo) { this.billNo = billNo; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public BigDecimal getPayableAmount() { return payableAmount; }
  public void setPayableAmount(BigDecimal payableAmount) { this.payableAmount = payableAmount; }
  public LocalDate getDueDate() { return dueDate; }
  public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
