package cc.ivera.alop.invoice.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code invoice_provider_file} rows (Nuonuo PDF/OFD/XML URLs). */
public class InvoiceProviderFileRowEntity {
  private Long id;
  private Long tenantId;
  private Long invoiceId;
  private String provider;
  private String providerSerialNo;
  private String pdfUrl;
  private String ofdUrl;
  private String xmlUrl;
  private String imgUrls;
  private String urlSource;
  private LocalDateTime syncedAt;
  private LocalDateTime expiresAt;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getInvoiceId() { return invoiceId; }
  public void setInvoiceId(Long invoiceId) { this.invoiceId = invoiceId; }
  public String getProvider() { return provider; }
  public void setProvider(String provider) { this.provider = provider; }
  public String getProviderSerialNo() { return providerSerialNo; }
  public void setProviderSerialNo(String providerSerialNo) { this.providerSerialNo = providerSerialNo; }
  public String getPdfUrl() { return pdfUrl; }
  public void setPdfUrl(String pdfUrl) { this.pdfUrl = pdfUrl; }
  public String getOfdUrl() { return ofdUrl; }
  public void setOfdUrl(String ofdUrl) { this.ofdUrl = ofdUrl; }
  public String getXmlUrl() { return xmlUrl; }
  public void setXmlUrl(String xmlUrl) { this.xmlUrl = xmlUrl; }
  public String getImgUrls() { return imgUrls; }
  public void setImgUrls(String imgUrls) { this.imgUrls = imgUrls; }
  public String getUrlSource() { return urlSource; }
  public void setUrlSource(String urlSource) { this.urlSource = urlSource; }
  public LocalDateTime getSyncedAt() { return syncedAt; }
  public void setSyncedAt(LocalDateTime syncedAt) { this.syncedAt = syncedAt; }
  public LocalDateTime getExpiresAt() { return expiresAt; }
  public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
