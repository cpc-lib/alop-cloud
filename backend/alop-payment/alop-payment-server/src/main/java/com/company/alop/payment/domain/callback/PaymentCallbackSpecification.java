package com.company.alop.payment.domain.callback;

import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.model.PaymentDomainException;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import java.math.BigDecimal;

public final class PaymentCallbackSpecification {
  private PaymentCallbackSpecification() {}

  public static void verify(PaymentOrder order, TenantPaymentMerchant merchant, long trustedTenantId,
      String callbackMerchantId, String callbackAppId, BigDecimal amount, String currency) {
    if (order == null || merchant == null || amount == null || currency == null) {
      throw new PaymentDomainException("PAYMENT_CALLBACK_INVALID", "callback facts are required");
    }
    merchant.requireTenant(trustedTenantId);
    if (order.tenantId() != trustedTenantId) {
      throw new PaymentDomainException("PAYMENT_TENANT_MISMATCH", "trusted tenant does not own order");
    }
    if (!merchant.identity().merchantId().equals(callbackMerchantId)
        || !java.util.Objects.equals(merchant.identity().appId(), callbackAppId)) {
      throw new PaymentDomainException("PAYMENT_MERCHANT_MISMATCH", "callback merchant identity does not match config");
    }
    if (order.amount().amount().compareTo(amount) != 0) {
      throw new PaymentDomainException("PAYMENT_AMOUNT_MISMATCH", "callback amount must match exactly");
    }
    if (!order.amount().currency().equalsIgnoreCase(currency.trim())) {
      throw new PaymentDomainException("PAYMENT_CURRENCY_MISMATCH", "callback currency does not match");
    }
  }
}
