package cc.ivera.alop.payment.api.dto;

import cc.ivera.alop.payment.api.enums.PaymentAttemptStatus;
import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.api.enums.PaymentMethod;
import java.time.Instant;
import java.util.Map;

public record PaymentAttemptView(
    String attemptNo, PaymentChannel channel, PaymentMethod paymentMethod,
    PaymentAttemptStatus status, Instant expireAt, Map<String, Object> clientAction) {}
