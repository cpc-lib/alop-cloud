package cc.ivera.alop.operations.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Strongly-typed MyBatis persistence entity for {@code work_order_charge}.
 */
public class WorkOrderChargeEntity {

  private Long id;
  private Long tenantId;
  private Long workOrderId;
  private String chargeMode;
  private String payerType;
  private String responsibilityReason;
  private BigDecimal materialFee;
  private BigDecimal laborFee;
  private BigDecimal totalAmount;
  private BigDecimal vendorSettleAmount;
  private String currency;
  private String paymentStatus;
  private Long billId;
  private Long apPayableId;
  private LocalDateTime userConfirmedAt;
  private Integer version;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }

  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }

  public Long getWorkOrderId() { return workOrderId; }
  public void setWorkOrderId(Long workOrderId) { this.workOrderId = workOrderId; }

  public String getChargeMode() { return chargeMode; }
  public void setChargeMode(String chargeMode) { this.chargeMode = chargeMode; }

  public String getPayerType() { return payerType; }
  public void setPayerType(String payerType) { this.payerType = payerType; }

  public String getResponsibilityReason() { return responsibilityReason; }
  public void setResponsibilityReason(String responsibilityReason) { this.responsibilityReason = responsibilityReason; }

  public BigDecimal getMaterialFee() { return materialFee; }
  public void setMaterialFee(BigDecimal materialFee) { this.materialFee = materialFee; }

  public BigDecimal getLaborFee() { return laborFee; }
  public void setLaborFee(BigDecimal laborFee) { this.laborFee = laborFee; }

  public BigDecimal getTotalAmount() { return totalAmount; }
  public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }

  public BigDecimal getVendorSettleAmount() { return vendorSettleAmount; }
  public void setVendorSettleAmount(BigDecimal vendorSettleAmount) { this.vendorSettleAmount = vendorSettleAmount; }

  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }

  public String getPaymentStatus() { return paymentStatus; }
  public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }

  public Long getBillId() { return billId; }
  public void setBillId(Long billId) { this.billId = billId; }

  public Long getApPayableId() { return apPayableId; }
  public void setApPayableId(Long apPayableId) { this.apPayableId = apPayableId; }

  public LocalDateTime getUserConfirmedAt() { return userConfirmedAt; }
  public void setUserConfirmedAt(LocalDateTime userConfirmedAt) { this.userConfirmedAt = userConfirmedAt; }

  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }

  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
