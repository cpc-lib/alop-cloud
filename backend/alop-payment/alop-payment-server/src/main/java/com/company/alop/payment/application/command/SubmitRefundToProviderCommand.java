package com.company.alop.payment.application.command;

public record SubmitRefundToProviderCommand(
    long tenantId, String refundNo, String providerRequestNo) {
  public SubmitRefundToProviderCommand {
    if (tenantId <= 0 || refundNo == null || refundNo.isBlank()
        || providerRequestNo == null || providerRequestNo.isBlank()) {
      throw new IllegalArgumentException("submit refund to provider command fields are required");
    }
  }
}
