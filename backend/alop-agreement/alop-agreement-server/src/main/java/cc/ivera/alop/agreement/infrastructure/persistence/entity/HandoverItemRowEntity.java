package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code handover_item}. */
public class HandoverItemRowEntity {
  private Long id;
  private Long tenantId;
  private Long handoverOrderId;
  private String itemType;
  private String itemName;
  private String beforeValue;
  private String afterValue;
  private BigDecimal amount;
  private Long evidenceFileId;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getHandoverOrderId() { return handoverOrderId; }
  public void setHandoverOrderId(Long handoverOrderId) { this.handoverOrderId = handoverOrderId; }
  public String getItemType() { return itemType; }
  public void setItemType(String itemType) { this.itemType = itemType; }
  public String getItemName() { return itemName; }
  public void setItemName(String itemName) { this.itemName = itemName; }
  public String getBeforeValue() { return beforeValue; }
  public void setBeforeValue(String beforeValue) { this.beforeValue = beforeValue; }
  public String getAfterValue() { return afterValue; }
  public void setAfterValue(String afterValue) { this.afterValue = afterValue; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public Long getEvidenceFileId() { return evidenceFileId; }
  public void setEvidenceFileId(Long evidenceFileId) { this.evidenceFileId = evidenceFileId; }
}
