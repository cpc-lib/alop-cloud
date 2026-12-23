package com.company.alop.payment.api.dto;

import java.util.List;

public record CreateRefundRequest(
    String amount, String reasonCode, String reason, List<Long> allocationIds) {
  public CreateRefundRequest {
    if (amount == null || reasonCode == null || reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("amount, reasonCode and reason are required");
    }
  }
}
