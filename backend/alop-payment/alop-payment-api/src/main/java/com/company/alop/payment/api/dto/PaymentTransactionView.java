package com.company.alop.payment.api.dto;

import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.StatusSource;
import java.time.Instant;

public record PaymentTransactionView(
    long transactionId, String attemptNo, PaymentChannel channel, String channelTradeNo,
    String providerStatus, Money amount, Money channelFeeAmount, Instant successAt,
    StatusSource statusSource) {}
