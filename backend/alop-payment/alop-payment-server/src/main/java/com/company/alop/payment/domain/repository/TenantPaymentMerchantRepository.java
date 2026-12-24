package com.company.alop.payment.domain.repository;

import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TenantPaymentMerchantRepository {

  List<TenantPaymentMerchant> listByTenant(long tenantId);

  Optional<TenantPaymentMerchant> findByTenantAndId(long tenantId, long merchantConfigId);

  Optional<TenantPaymentMerchant> findActiveMerchant(long tenantId, PaymentChannel channel, Instant now);

  boolean saveNew(TenantPaymentMerchant merchant, String certificateRef, long createdBy);
}
