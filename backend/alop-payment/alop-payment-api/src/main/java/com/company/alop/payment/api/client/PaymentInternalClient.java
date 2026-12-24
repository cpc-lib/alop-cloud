package com.company.alop.payment.api.client;

import com.company.alop.payment.api.dto.PaymentAttemptView;
import com.company.alop.payment.api.dto.PaymentOrderView;
import com.company.alop.payment.api.dto.PaymentTransactionView;
import com.company.alop.payment.api.dto.RefundOrderView;
import java.util.List;
import java.util.Optional;

/**
 * Published internal read contract for {@code alop-payment}.
 *
 * <p>Per ALOP Cloud V7.0 payment invariants, this contract intentionally exposes NO
 * {@code markPaymentSuccess} mutation API; payment truth comes only from verified provider
 * callbacks, provider status queries, or reconciliation-confirmed repair commands.
 */
public interface PaymentInternalClient {

  Optional<PaymentOrderView> getPaymentOrder(long tenantId, String paymentNo);

  Optional<PaymentAttemptView> getLatestAttempt(long tenantId, String paymentNo);

  List<PaymentTransactionView> listTransactions(long tenantId, String paymentNo);

  Optional<RefundOrderView> getRefundOrder(long tenantId, String refundNo);

  List<RefundOrderView> listRefundsByPayment(long tenantId, String paymentNo);
}
