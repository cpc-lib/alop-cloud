package cc.ivera.alop.payment.api.dto;

import cc.ivera.alop.payment.api.enums.MerchantMode;
import cc.ivera.alop.payment.api.enums.MerchantStatus;
import cc.ivera.alop.payment.api.enums.PaymentChannel;
import java.time.Instant;

public record PaymentMerchantView(
    long id, PaymentChannel channel, MerchantMode merchantMode, String merchantIdMasked,
    String appId, MerchantStatus status, Instant effectiveFrom, Instant effectiveTo) {}
