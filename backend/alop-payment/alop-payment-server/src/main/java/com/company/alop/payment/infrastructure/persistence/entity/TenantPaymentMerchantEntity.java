package com.company.alop.payment.infrastructure.persistence.entity;

import java.time.LocalDateTime;

public record TenantPaymentMerchantEntity(
    long id,
    long tenantId,
    String channel,
    String merchantMode,
    String merchantId,
    String appId,
    String credentialRef,
    String certificateRef,
    String status,
    int priority,
    LocalDateTime effectiveFrom,
    LocalDateTime effectiveTo) {}
