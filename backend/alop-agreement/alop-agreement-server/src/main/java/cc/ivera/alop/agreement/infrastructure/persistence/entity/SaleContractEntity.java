package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Strongly-typed MyBatis persistence projection for {@code sale_contract}. */
public class SaleContractEntity {
  private Long id;
  private String contractNo;
  private Long customerId;
  private String paymentMethod;
  private BigDecimal estimatedArea;
  private BigDecimal unitPrice;
  private Long escrowAccountId;
  private LocalDate plannedDeliveryDate;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getContractNo() { return contractNo; }
  public void setContractNo(String contractNo) { this.contractNo = contractNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public String getPaymentMethod() { return paymentMethod; }
  public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }
  public BigDecimal getEstimatedArea() { return estimatedArea; }
  public void setEstimatedArea(BigDecimal estimatedArea) { this.estimatedArea = estimatedArea; }
  public BigDecimal getUnitPrice() { return unitPrice; }
  public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
  public Long getEscrowAccountId() { return escrowAccountId; }
  public void setEscrowAccountId(Long escrowAccountId) { this.escrowAccountId = escrowAccountId; }
  public LocalDate getPlannedDeliveryDate() { return plannedDeliveryDate; }
  public void setPlannedDeliveryDate(LocalDate plannedDeliveryDate) { this.plannedDeliveryDate = plannedDeliveryDate; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
