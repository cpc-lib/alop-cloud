package cc.ivera.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed persistence projection for {@code offering} rows. */
public class OfferingRowEntity {
  private Long id;
  private Long tenantId;
  private Long resourceUnitId;
  private String offeringType;
  private String currency;
  private BigDecimal basePrice;
  private BigDecimal guidancePrice;
  private BigDecimal minimumPrice;
  private LocalDateTime validFrom;
  private LocalDateTime validTo;
  private Long minimumDurationMinutes;
  private Long maximumDurationMinutes;
  private String status;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public String getOfferingType() { return offeringType; }
  public void setOfferingType(String offeringType) { this.offeringType = offeringType; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public BigDecimal getBasePrice() { return basePrice; }
  public void setBasePrice(BigDecimal basePrice) { this.basePrice = basePrice; }
  public BigDecimal getGuidancePrice() { return guidancePrice; }
  public void setGuidancePrice(BigDecimal guidancePrice) { this.guidancePrice = guidancePrice; }
  public BigDecimal getMinimumPrice() { return minimumPrice; }
  public void setMinimumPrice(BigDecimal minimumPrice) { this.minimumPrice = minimumPrice; }
  public LocalDateTime getValidFrom() { return validFrom; }
  public void setValidFrom(LocalDateTime validFrom) { this.validFrom = validFrom; }
  public LocalDateTime getValidTo() { return validTo; }
  public void setValidTo(LocalDateTime validTo) { this.validTo = validTo; }
  public Long getMinimumDurationMinutes() { return minimumDurationMinutes; }
  public void setMinimumDurationMinutes(Long minimumDurationMinutes) { this.minimumDurationMinutes = minimumDurationMinutes; }
  public Long getMaximumDurationMinutes() { return maximumDurationMinutes; }
  public void setMaximumDurationMinutes(Long maximumDurationMinutes) { this.maximumDurationMinutes = maximumDurationMinutes; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
