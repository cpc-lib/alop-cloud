package cc.ivera.alop.ownersettlement.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code owner_settlement_rule} rows. */
public class SettlementRuleRowEntity {
  private Long id;
  private Long tenantId;
  private Long ownerOperatingAgreementId;
  private String ruleType;
  private String ruleJson;
  private LocalDateTime effectiveFrom;
  private LocalDateTime effectiveTo;
  private Integer versionNo;
  private String status;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getOwnerOperatingAgreementId() { return ownerOperatingAgreementId; }
  public void setOwnerOperatingAgreementId(Long ownerOperatingAgreementId) { this.ownerOperatingAgreementId = ownerOperatingAgreementId; }
  public String getRuleType() { return ruleType; }
  public void setRuleType(String ruleType) { this.ruleType = ruleType; }
  public String getRuleJson() { return ruleJson; }
  public void setRuleJson(String ruleJson) { this.ruleJson = ruleJson; }
  public LocalDateTime getEffectiveFrom() { return effectiveFrom; }
  public void setEffectiveFrom(LocalDateTime effectiveFrom) { this.effectiveFrom = effectiveFrom; }
  public LocalDateTime getEffectiveTo() { return effectiveTo; }
  public void setEffectiveTo(LocalDateTime effectiveTo) { this.effectiveTo = effectiveTo; }
  public Integer getVersionNo() { return versionNo; }
  public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
