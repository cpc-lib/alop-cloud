package cc.ivera.alop.agreement.infrastructure.persistence.entity;

/** Strongly-typed MyBatis persistence projection for {@code sale_inventory_guard}. */
public class SaleInventoryGuardEntity {
  private String saleStatus;
  private Integer version;

  public String getSaleStatus() { return saleStatus; }
  public void setSaleStatus(String saleStatus) { this.saleStatus = saleStatus; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
