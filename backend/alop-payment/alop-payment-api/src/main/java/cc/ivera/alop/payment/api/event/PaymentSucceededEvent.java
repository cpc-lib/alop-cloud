package cc.ivera.alop.payment.api.event;

import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.api.enums.StatusSource;
import cc.ivera.alop.payment.api.dto.PaymentBusinessTarget;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record PaymentSucceededEvent(
    long paymentOrderId, String paymentNo, long attemptId, String attemptNo,
    long transactionId, PaymentChannel channel, String paymentMethod, String channelTradeNo,
    String providerMerchantId, String providerAppId, long customerId, BigDecimal amount,
    String currency, Instant paidAt, StatusSource statusSource, boolean lateSuccess,
    List<PaymentBusinessTarget> businessRelations) {}
