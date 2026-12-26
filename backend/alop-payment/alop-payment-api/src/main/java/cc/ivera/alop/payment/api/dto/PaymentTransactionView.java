package cc.ivera.alop.payment.api.dto;

import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.api.enums.StatusSource;
import java.time.Instant;

public record PaymentTransactionView(
    long transactionId, String attemptNo, PaymentChannel channel, String channelTradeNo,
    String providerStatus, Money amount, Money channelFeeAmount, Instant successAt,
    StatusSource statusSource) {}
