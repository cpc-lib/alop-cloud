package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code security_deposit_account} rows. */
public class SecurityDepositRowEntity {
  private Long id;
  private Long tenantId;
  private Long agreementId;
  private Long customerId;
  private String currency;
  private BigDecimal requiredAmount;
  private BigDecimal receivedAmount;
  private BigDecimal deductedAmount;
  private BigDecimal refundedAmount;
  private BigDecimal reservedRefundAmount;
  private BigDecimal availableBalance;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public BigDecimal getRequiredAmount() { return requiredAmount; }
  public void setRequiredAmount(BigDecimal requiredAmount) { this.requiredAmount = requiredAmount; }
  public BigDecimal getReceivedAmount() { return receivedAmount; }
  public void setReceivedAmount(BigDecimal receivedAmount) { this.receivedAmount = receivedAmount; }
  public BigDecimal getDeductedAmount() { return deductedAmount; }
  public void setDeductedAmount(BigDecimal deductedAmount) { this.deductedAmount = deductedAmount; }
  public BigDecimal getRefundedAmount() { return refundedAmount; }
  public void setRefundedAmount(BigDecimal refundedAmount) { this.refundedAmount = refundedAmount; }
  public BigDecimal getReservedRefundAmount() { return reservedRefundAmount; }
  public void setReservedRefundAmount(BigDecimal reservedRefundAmount) { this.reservedRefundAmount = reservedRefundAmount; }
  public BigDecimal getAvailableBalance() { return availableBalance; }
  public void setAvailableBalance(BigDecimal availableBalance) { this.availableBalance = availableBalance; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
