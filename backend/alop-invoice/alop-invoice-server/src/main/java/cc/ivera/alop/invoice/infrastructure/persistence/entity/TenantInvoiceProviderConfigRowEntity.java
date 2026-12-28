package cc.ivera.alop.invoice.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code tenant_invoice_provider_config} rows. */
public class TenantInvoiceProviderConfigRowEntity {
  private Long id;
  private Long tenantId;
  private String providerCode;
  private String authMode;
  private String salerTaxNum;
  private String salerName;
  private String appKey;
  private String credentialRef;
  private String tokenRef;
  private String callbackSecretRef;
  private String defaultClerk;
  private String status;
  private LocalDateTime effectiveFrom;
  private LocalDateTime effectiveTo;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getProviderCode() { return providerCode; }
  public void setProviderCode(String providerCode) { this.providerCode = providerCode; }
  public String getAuthMode() { return authMode; }
  public void setAuthMode(String authMode) { this.authMode = authMode; }
  public String getSalerTaxNum() { return salerTaxNum; }
  public void setSalerTaxNum(String salerTaxNum) { this.salerTaxNum = salerTaxNum; }
  public String getSalerName() { return salerName; }
  public void setSalerName(String salerName) { this.salerName = salerName; }
  public String getAppKey() { return appKey; }
  public void setAppKey(String appKey) { this.appKey = appKey; }
  public String getCredentialRef() { return credentialRef; }
  public void setCredentialRef(String credentialRef) { this.credentialRef = credentialRef; }
  public String getTokenRef() { return tokenRef; }
  public void setTokenRef(String tokenRef) { this.tokenRef = tokenRef; }
  public String getCallbackSecretRef() { return callbackSecretRef; }
  public void setCallbackSecretRef(String callbackSecretRef) { this.callbackSecretRef = callbackSecretRef; }
  public String getDefaultClerk() { return defaultClerk; }
  public void setDefaultClerk(String defaultClerk) { this.defaultClerk = defaultClerk; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getEffectiveFrom() { return effectiveFrom; }
  public void setEffectiveFrom(LocalDateTime effectiveFrom) { this.effectiveFrom = effectiveFrom; }
  public LocalDateTime getEffectiveTo() { return effectiveTo; }
  public void setEffectiveTo(LocalDateTime effectiveTo) { this.effectiveTo = effectiveTo; }
}
