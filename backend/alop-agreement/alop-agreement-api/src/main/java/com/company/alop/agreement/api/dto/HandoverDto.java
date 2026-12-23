package com.company.alop.agreement.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Handover order with meter/readings snapshot items. */
public record HandoverDto(
    long id,
    long tenantId,
    String handoverNo,
    long agreementId,
    String handoverType,
    Instant plannedAt,
    Instant completedAt,
    String status,
    Long signedFileId,
    List<HandoverItemDto> items) {

  public record HandoverItemDto(
      long id,
      String itemType,
      String itemName,
      String beforeValue,
      String afterValue,
      BigDecimal amount,
      Long evidenceFileId) {}
}
