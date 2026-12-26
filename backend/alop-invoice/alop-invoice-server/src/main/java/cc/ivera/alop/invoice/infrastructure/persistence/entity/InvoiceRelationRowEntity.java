package cc.ivera.alop.invoice.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code invoice_relation} rows. */
public class InvoiceRelationRowEntity {
  private Long id;
  private Long tenantId;
  private Long sourceInvoiceId;
  private Long targetInvoiceId;
  private String relationType;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getSourceInvoiceId() { return sourceInvoiceId; }
  public void setSourceInvoiceId(Long sourceInvoiceId) { this.sourceInvoiceId = sourceInvoiceId; }
  public Long getTargetInvoiceId() { return targetInvoiceId; }
  public void setTargetInvoiceId(Long targetInvoiceId) { this.targetInvoiceId = targetInvoiceId; }
  public String getRelationType() { return relationType; }
  public void setRelationType(String relationType) { this.relationType = relationType; }
}
