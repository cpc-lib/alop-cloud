package com.company.alop.payment.api.dto;

import com.company.alop.payment.api.enums.MerchantMode;
import com.company.alop.payment.api.enums.MerchantStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import java.time.Instant;

public record PaymentMerchantView(
    long id, PaymentChannel channel, MerchantMode merchantMode, String merchantIdMasked,
    String appId, MerchantStatus status, Instant effectiveFrom, Instant effectiveTo) {}
