package com.company.alop.crm.api.dto;

import com.company.alop.crm.api.enums.QuotationStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record QuotationDto(
    long id,
    long tenantId,
    String quotationNo,
    long customerId,
    long opportunityId,
    int currentVersionNo,
    QuotationStatus status,
    int version,
    Version current) {

  public record Version(
      long id,
      int versionNo,
      String currency,
      Instant validFrom,
      Instant validUntil,
      BigDecimal subtotalAmount,
      BigDecimal discountAmount,
      BigDecimal totalAmount,
      BigDecimal depositAmount,
      QuotationStatus status,
      List<Item> items) {}

  public record Item(
      long id,
      long resourceUnitId,
      long offeringId,
      BigDecimal quantity,
      BigDecimal unitPrice,
      BigDecimal floorPrice,
      BigDecimal discountAmount,
      BigDecimal finalAmount) {}
}
