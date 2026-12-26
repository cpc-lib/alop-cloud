package cc.ivera.alop.payment.application.command;

import cc.ivera.alop.payment.api.enums.PaymentChannel;

public record QueryRefundProviderCommand(
    long tenantId, String refundNo, PaymentChannel channel, String triggerSource) {
  public QueryRefundProviderCommand {
    if (tenantId <= 0 || refundNo == null || refundNo.isBlank() || channel == null) {
      throw new IllegalArgumentException("query refund provider command fields are required");
    }
  }
}
