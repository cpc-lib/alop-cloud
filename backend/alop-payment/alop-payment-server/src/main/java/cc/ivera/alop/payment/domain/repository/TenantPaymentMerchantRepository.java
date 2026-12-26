package cc.ivera.alop.payment.domain.repository;

import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TenantPaymentMerchantRepository {

  List<TenantPaymentMerchant> listByTenant(long tenantId);

  Optional<TenantPaymentMerchant> findByTenantAndId(long tenantId, long merchantConfigId);

  Optional<TenantPaymentMerchant> findActiveMerchant(long tenantId, PaymentChannel channel, Instant now);

  boolean saveNew(TenantPaymentMerchant merchant, String certificateRef, long createdBy);
}
