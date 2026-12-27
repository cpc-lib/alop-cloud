package cc.ivera.alop.finance.application.service;

import java.math.BigDecimal;

/**
 * Port bridging security-deposit refunds in {@code alop-finance} into {@code alop-payment}
 * {@code withdraw_order} rows via internal token-verified HTTP API (never cross-DB writes).
 */
public interface FinancePaymentWithdrawPort {

  record CreateDepositWithdrawReq(
      long tenantId,
      long applicantUserId,
      String withdrawNo,
      long sourceId,
      String channel,
      String merchantMode,
      String credentialRef,
      BigDecimal amount,
      String currency,
      String payeeName,
      String payeeAccount,
      String payeeBankName,
      String originalPaymentNo) {}

  record CreateDepositWithdrawRes(
      String withdrawNo,
      String status,
      String providerBillNo) {}

  CreateDepositWithdrawRes createWithdrawOrder(CreateDepositWithdrawReq req);
}
