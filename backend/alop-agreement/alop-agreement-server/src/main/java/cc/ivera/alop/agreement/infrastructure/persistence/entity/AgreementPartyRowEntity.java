package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code agreement_party}. */
public class AgreementPartyRowEntity {
  private Long id;
  private Long tenantId;
  private Long agreementId;
  private String partyRole;
  private String partyType;
  private Long customerId;
  private Long organizationId;
  private String legalNameSnapshot;
  private String taxNoSnapshot;
  private String contactNameSnapshot;
  private String emailMaskedSnapshot;
  private LocalDateTime effectiveFrom;
  private LocalDateTime effectiveTo;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public String getPartyRole() { return partyRole; }
  public void setPartyRole(String partyRole) { this.partyRole = partyRole; }
  public String getPartyType() { return partyType; }
  public void setPartyType(String partyType) { this.partyType = partyType; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public Long getOrganizationId() { return organizationId; }
  public void setOrganizationId(Long organizationId) { this.organizationId = organizationId; }
  public String getLegalNameSnapshot() { return legalNameSnapshot; }
  public void setLegalNameSnapshot(String legalNameSnapshot) { this.legalNameSnapshot = legalNameSnapshot; }
  public String getTaxNoSnapshot() { return taxNoSnapshot; }
  public void setTaxNoSnapshot(String taxNoSnapshot) { this.taxNoSnapshot = taxNoSnapshot; }
  public String getContactNameSnapshot() { return contactNameSnapshot; }
  public void setContactNameSnapshot(String contactNameSnapshot) { this.contactNameSnapshot = contactNameSnapshot; }
  public String getEmailMaskedSnapshot() { return emailMaskedSnapshot; }
  public void setEmailMaskedSnapshot(String emailMaskedSnapshot) { this.emailMaskedSnapshot = emailMaskedSnapshot; }
  public LocalDateTime getEffectiveFrom() { return effectiveFrom; }
  public void setEffectiveFrom(LocalDateTime effectiveFrom) { this.effectiveFrom = effectiveFrom; }
  public LocalDateTime getEffectiveTo() { return effectiveTo; }
  public void setEffectiveTo(LocalDateTime effectiveTo) { this.effectiveTo = effectiveTo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
