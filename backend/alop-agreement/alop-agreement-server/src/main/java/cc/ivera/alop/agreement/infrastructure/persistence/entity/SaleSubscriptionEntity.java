package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis persistence projection for {@code sale_subscription}. */
public class SaleSubscriptionEntity {
  private Long id;
  private Long tenantId;
  private Long permitId;
  private Long assetId;
  private Long customerId;
  private String deliveryMode;
  private BigDecimal agreedTotalPrice;
  private BigDecimal depositAmount;
  private String depositRule;
  private Long orgId;
  private Long teamId;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getPermitId() { return permitId; }
  public void setPermitId(Long permitId) { this.permitId = permitId; }
  public Long getAssetId() { return assetId; }
  public void setAssetId(Long assetId) { this.assetId = assetId; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public String getDeliveryMode() { return deliveryMode; }
  public void setDeliveryMode(String deliveryMode) { this.deliveryMode = deliveryMode; }
  public BigDecimal getAgreedTotalPrice() { return agreedTotalPrice; }
  public void setAgreedTotalPrice(BigDecimal agreedTotalPrice) { this.agreedTotalPrice = agreedTotalPrice; }
  public BigDecimal getDepositAmount() { return depositAmount; }
  public void setDepositAmount(BigDecimal depositAmount) { this.depositAmount = depositAmount; }
  public String getDepositRule() { return depositRule; }
  public void setDepositRule(String depositRule) { this.depositRule = depositRule; }
  public Long getOrgId() { return orgId; }
  public void setOrgId(Long orgId) { this.orgId = orgId; }
  public Long getTeamId() { return teamId; }
  public void setTeamId(Long teamId) { this.teamId = teamId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
