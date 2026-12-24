package com.company.alop.payment.infrastructure.payout;

import java.math.BigDecimal;

/**
 * Unified real payout/refund port isolated per tenant TENANT_DIRECT credential_ref.
 * Implementations MUST fail-closed (503) when real merchant certificates/keys are not configured,
 * and MUST return UNKNOWN on network timeouts (never blind retry).
 */
public interface PayoutChannelPort {

  String channel();

  record PayoutRequest(
      long tenantId,
      String withdrawNo,
      String merchantMode,
      String credentialRef,
      BigDecimal amount,
      String currency,
      String payeeName,
      String payeeAccount,
      String payeeBankName,
      String originalPaymentNo,
      String remark) {}

  /**
   * Outcome status: SUCCEEDED | WAIT_USER_CONFIRM | UNKNOWN | FAILED
   */
  record PayoutResult(
      String outcome,
      String providerBillNo,
      String failReason) {}

  PayoutResult submit(PayoutRequest request);

  PayoutResult queryStatus(String withdrawNo, String merchantMode, String credentialRef);
}
