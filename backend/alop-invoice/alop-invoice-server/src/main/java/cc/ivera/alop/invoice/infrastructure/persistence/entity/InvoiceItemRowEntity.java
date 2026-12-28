package cc.ivera.alop.invoice.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code invoice_item} rows. */
public class InvoiceItemRowEntity {
  private Long id;
  private Long invoiceId;
  private String itemName;
  private BigDecimal taxRate;
  private BigDecimal amount;
  private BigDecimal taxAmount;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getInvoiceId() { return invoiceId; }
  public void setInvoiceId(Long invoiceId) { this.invoiceId = invoiceId; }
  public String getItemName() { return itemName; }
  public void setItemName(String itemName) { this.itemName = itemName; }
  public BigDecimal getTaxRate() { return taxRate; }
  public void setTaxRate(BigDecimal taxRate) { this.taxRate = taxRate; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public BigDecimal getTaxAmount() { return taxAmount; }
  public void setTaxAmount(BigDecimal taxAmount) { this.taxAmount = taxAmount; }
}
