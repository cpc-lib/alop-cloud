package com.company.alop.payment.api.event;

import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.StatusSource;
import com.company.alop.payment.api.dto.PaymentBusinessTarget;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record PaymentSucceededEvent(
    long paymentOrderId, String paymentNo, long attemptId, String attemptNo,
    long transactionId, PaymentChannel channel, String paymentMethod, String channelTradeNo,
    String providerMerchantId, String providerAppId, long customerId, BigDecimal amount,
    String currency, Instant paidAt, StatusSource statusSource, boolean lateSuccess,
    List<PaymentBusinessTarget> businessRelations) {}
