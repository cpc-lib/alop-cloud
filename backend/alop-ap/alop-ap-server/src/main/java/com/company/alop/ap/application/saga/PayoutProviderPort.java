package com.company.alop.ap.application.saga;

import com.company.alop.ap.domain.model.Money;

/**
 * Anticorruption port for submitting AP payout disbursements to an external bank/provider channel.
 * Implementations must return {@code UNKNOWN} on timeout/ambiguous responses rather than guessing.
 */
@FunctionalInterface
public interface PayoutProviderPort {

  enum ProviderResult {
    SUCCESS,
    FAILED,
    UNKNOWN
  }

  record PayoutSubmitResponse(
      ProviderResult result,
      String providerMerchantId,
      String channelTradeNo,
      String message) {
    public static PayoutSubmitResponse unknown(String message) {
      return new PayoutSubmitResponse(ProviderResult.UNKNOWN, null, null, message);
    }
  }

  PayoutSubmitResponse submitPayout(
      long tenantId,
      String payoutNo,
      String channel,
      String providerRequestNo,
      Money amount);
}
