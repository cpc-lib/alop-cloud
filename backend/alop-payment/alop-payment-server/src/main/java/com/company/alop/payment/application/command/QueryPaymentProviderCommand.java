package com.company.alop.payment.application.command;

import com.company.alop.payment.api.enums.PaymentChannel;

public record QueryPaymentProviderCommand(
    long tenantId, String paymentNo, PaymentChannel channel, String triggerSource) {
  public QueryPaymentProviderCommand {
    if (tenantId <= 0 || paymentNo == null || paymentNo.isBlank() || channel == null) {
      throw new IllegalArgumentException("query payment provider command fields are required");
    }
  }
}
