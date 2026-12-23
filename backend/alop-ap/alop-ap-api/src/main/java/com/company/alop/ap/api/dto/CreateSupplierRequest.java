package com.company.alop.ap.api.dto;

import com.company.alop.ap.api.enums.SupplierType;

/** API command for creating a tokenized AP supplier. */
public record CreateSupplierRequest(
    String supplierName,
    SupplierType supplierType,
    String taxNo,
    String bankName,
    String bankAccountToken) {
  public CreateSupplierRequest {
    if (supplierName == null || supplierName.isBlank() || supplierType == null) {
      throw new IllegalArgumentException("supplierName and supplierType are required");
    }
    supplierName = supplierName.trim();
    if (bankAccountToken != null && bankAccountToken.isBlank()) {
      throw new IllegalArgumentException("bankAccountToken must not be blank");
    }
  }
}
