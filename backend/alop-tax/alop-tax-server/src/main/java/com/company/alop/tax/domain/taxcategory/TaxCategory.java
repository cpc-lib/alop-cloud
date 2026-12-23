package com.company.alop.tax.domain.taxcategory;

import java.util.Objects;

public final class TaxCategory {

  private final long id;
  private final long tenantId;
  private final String categoryCode;
  private String categoryName;
  private boolean active;

  private TaxCategory(long id, long tenantId, String categoryCode, String categoryName) {
    if (id <= 0 || tenantId < 0 || categoryCode == null || categoryCode.isBlank()
        || categoryName == null || categoryName.isBlank()) {
      throw new IllegalArgumentException("tax category fields are invalid");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.categoryCode = categoryCode.trim();
    this.categoryName = categoryName.trim();
    this.active = true;
  }

  public static TaxCategory active(long id, long tenantId, String categoryCode, String categoryName) {
    return new TaxCategory(id, tenantId, categoryCode, categoryName);
  }

  public void rename(String ignored) {
    throw new UnsupportedOperationException("tax category code and published category are immutable");
  }

  public void deactivate() {
    active = false;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String categoryCode() { return categoryCode; }
  public String categoryName() { return categoryName; }
  public boolean active() { return active; }
}
