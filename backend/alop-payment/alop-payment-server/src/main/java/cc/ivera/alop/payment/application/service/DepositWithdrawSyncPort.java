package cc.ivera.alop.payment.application.service;

import java.math.BigDecimal;

/**
 * Port notifying {@code alop-finance} when a {@code DEPOSIT_REFUND} {@code withdraw_order}
 * reaches an outcome ({@code SUCCEEDED}, {@code FAILED}, {@code WAIT_USER_CONFIRM}, {@code UNKNOWN})
 * via internal token-verified HTTP API (never cross-DB writes).
 */
public interface DepositWithdrawSyncPort {

  record WithdrawStatusSyncReq(
      long tenantId,
      long withdrawId,
      String withdrawNo,
      long depositAccountId,
      String status,
      BigDecimal amount,
      String currency,
      String providerBillNo,
      String failReason,
      Long reviewerId) {}

  void syncDepositWithdrawStatus(WithdrawStatusSyncReq req);
}
