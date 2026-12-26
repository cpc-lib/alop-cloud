package cc.ivera.alop.payment.application.command;

import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.api.enums.ProviderResultType;
import java.math.BigDecimal;
import java.time.Instant;

public record HandleRefundCallbackCommand(
    PaymentChannel channel,
    String refundNo,
    String providerRefundNo,
    BigDecimal refundAmount,
    String currency,
    ProviderResultType resultType,
    String bodyHash,
    boolean signatureValid,
    Instant receivedAt) {
  public HandleRefundCallbackCommand {
    if (channel == null || refundNo == null || refundNo.isBlank() || resultType == null
        || bodyHash == null || bodyHash.isBlank() || receivedAt == null) {
      throw new IllegalArgumentException("handle refund callback command fields are required");
    }
  }
}
