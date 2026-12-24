package com.company.alop.ap.application.service;

import java.math.BigDecimal;

/**
 * Port bridging approved AP payment requests (external technician commissions / owner settlements)
 * into alop-payment withdraw_order records via internal mTLS/token API (never cross-DB writes).
 */
public interface PaymentWithdrawBridgePort {

  record CreateWithdrawBridgeReq(
      long tenantId,
      long applicantUserId,
      String withdrawNo,
      String sourceType,
      long sourceId,
      String channel,
      String merchantMode,
      String credentialRef,
      BigDecimal amount,
      String currency,
      String payeeName,
      String payeeAccount,
      String payeeBankName) {}

  record CreateWithdrawBridgeRes(
      String withdrawNo,
      String status,
      String providerBillNo) {}

  CreateWithdrawBridgeRes createWithdrawOrder(CreateWithdrawBridgeReq req);
}
