package com.company.alop.payment.domain.repository;

import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import java.util.List;
import java.util.Optional;

public interface PaymentTransactionRepository {

  Optional<PaymentTransaction> findByProviderTradeNo(PaymentChannel channel, String channelTradeNo);

  List<PaymentTransaction> listByOrder(long tenantId, long paymentOrderId);

  Optional<Long> findLatestSucceededTransactionId(long tenantId, long paymentOrderId);

  boolean save(PaymentTransaction transaction, String rawPayloadHash);
}
