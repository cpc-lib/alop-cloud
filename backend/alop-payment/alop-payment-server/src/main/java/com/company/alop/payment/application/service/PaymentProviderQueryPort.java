package com.company.alop.payment.application.service;

import java.math.BigDecimal;

/**
 * External provider status-query port used by {@code PaymentUnknownQueryJob} and
 * {@code RefundUnknownQueryJob}. Implementations must never fabricate {@code SUCCEEDED}
 * when the upstream provider state cannot be authoritatively confirmed.
 */
public interface PaymentProviderQueryPort {

  record QueryResult(String outcome, String providerTradeNo, BigDecimal amount, String currency) {
    public static QueryResult unknown() {
      return new QueryResult("UNKNOWN", null, null, null);
    }
  }

  QueryResult queryPayment(long tenantId, String channel, String paymentNo);

  QueryResult queryRefund(long tenantId, String channel, String refundNo);

  static PaymentProviderQueryPort unknownOnly() {
    return new PaymentProviderQueryPort() {
      @Override
      public QueryResult queryPayment(long tenantId, String channel, String paymentNo) {
        return QueryResult.unknown();
      }

      @Override
      public QueryResult queryRefund(long tenantId, String channel, String refundNo) {
        return QueryResult.unknown();
      }
    };
  }
}
