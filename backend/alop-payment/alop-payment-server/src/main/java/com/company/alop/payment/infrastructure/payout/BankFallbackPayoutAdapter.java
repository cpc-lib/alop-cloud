package com.company.alop.payment.infrastructure.payout;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;

/**
 * Fallback payout adapter for expired (>1 year) original-route deposit refunds
 * requiring real-name bank account transfer and finance dual-review bank receipt upload.
 */
public class BankFallbackPayoutAdapter implements PayoutChannelPort {

  private static final ErrorDefinition BANK_DIRECT_NOT_CONFIGURED =
      new ErrorDefinition("BANK_FALLBACK_NOT_CONFIGURED", 503, false,
          "Corporate bank-direct payout channel is not configured; complete manually with bank receipt");

  @Override
  public String channel() {
    return "BANK_FALLBACK";
  }

  @Override
  public PayoutResult submit(PayoutRequest request) {
    if (request.payeeName() == null || request.payeeName().isBlank()
        || request.payeeAccount() == null || request.payeeAccount().isBlank()) {
      throw new IllegalArgumentException("payeeName and payeeAccount are required for BANK_FALLBACK");
    }
    throw new BusinessException(BANK_DIRECT_NOT_CONFIGURED);
  }

  @Override
  public PayoutResult queryStatus(String withdrawNo, String merchantMode, String credentialRef) {
    return new PayoutResult("UNKNOWN", null, "Bank fallback requires manual receipt confirmation");
  }
}
