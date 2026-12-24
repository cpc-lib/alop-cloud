package com.company.alop.payment.interfaces.internal;

import com.company.alop.payment.api.client.PaymentInternalClient;
import com.company.alop.payment.api.dto.Money;
import com.company.alop.payment.api.dto.PaymentAttemptView;
import com.company.alop.payment.api.dto.PaymentOrderView;
import com.company.alop.payment.api.dto.PaymentTransactionView;
import com.company.alop.payment.api.dto.RefundOrderView;
import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.api.enums.RefundOrderStatus;
import com.company.alop.payment.application.service.PaymentService;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import com.company.alop.payment.domain.repository.PaymentAttemptRepository;
import com.company.alop.payment.domain.repository.PaymentTransactionRepository;
import com.company.alop.payment.domain.repository.RefundOrderRepository;
import com.company.alop.payment.application.assembler.PaymentViewAssembler;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Internal read-only facade implementing {@link PaymentInternalClient}.
 * Intentionally exposes NO {@code markPaymentSuccess} API.
 */
public final class PaymentInternalQueryFacade implements PaymentInternalClient {

  private final PaymentService paymentService;
  private final PaymentAttemptRepository attemptRepository;
  private final PaymentTransactionRepository transactionRepository;
  private final RefundOrderRepository refundOrderRepository;
  private final PaymentViewAssembler assembler;

  public PaymentInternalQueryFacade(
      PaymentService paymentService,
      PaymentAttemptRepository attemptRepository,
      PaymentTransactionRepository transactionRepository,
      RefundOrderRepository refundOrderRepository,
      PaymentViewAssembler assembler) {
    this.paymentService = Objects.requireNonNull(paymentService);
    this.attemptRepository = Objects.requireNonNull(attemptRepository);
    this.transactionRepository = Objects.requireNonNull(transactionRepository);
    this.refundOrderRepository = Objects.requireNonNull(refundOrderRepository);
    this.assembler = Objects.requireNonNull(assembler);
  }

  @Override
  public Optional<PaymentOrderView> getPaymentOrder(long tenantId, String paymentNo) {
    try {
      return paymentService.findByPaymentNo(tenantId, paymentNo).map(rec -> {
        PaymentOrderStatus status = mapStatus(rec.status());
        PaymentAttemptView attemptView = getLatestAttempt(tenantId, paymentNo).orElse(null);
        String processingState = (attemptView != null && attemptView.status().name().equals("UNKNOWN"))
            ? "UNKNOWN" : status.name();
        Money amount = new Money(rec.amount().setScale(2), rec.currency());
        return new PaymentOrderView(
            rec.paymentNo(), rec.customerId(), amount, status, processingState,
            Instant.EPOCH, null, amount, attemptView, List.of());
      });
    } catch (SQLException ex) {
      throw new IllegalStateException("failed to load payment order " + paymentNo, ex);
    }
  }

  @Override
  public Optional<PaymentAttemptView> getLatestAttempt(long tenantId, String paymentNo) {
    try {
      return paymentService.findByPaymentNo(tenantId, paymentNo)
          .flatMap(rec -> attemptRepository.findLatestByOrder(tenantId, rec.id()))
          .map((PaymentAttempt a) -> assembler.toAttemptView(a, a.providerRequestNo(), Map.of()));
    } catch (SQLException ex) {
      throw new IllegalStateException("failed to load latest attempt for " + paymentNo, ex);
    }
  }

  @Override
  public List<PaymentTransactionView> listTransactions(long tenantId, String paymentNo) {
    try {
      return paymentService.findByPaymentNo(tenantId, paymentNo)
          .map(rec -> transactionRepository.listByOrder(tenantId, rec.id()).stream()
              .map((PaymentTransaction tx) -> assembler.toTransactionView(tx, null))
              .toList())
          .orElse(List.of());
    } catch (SQLException ex) {
      throw new IllegalStateException("failed to list transactions for " + paymentNo, ex);
    }
  }

  @Override
  public Optional<RefundOrderView> getRefundOrder(long tenantId, String refundNo) {
    return refundOrderRepository.findByTenantAndRefundNo(tenantId, refundNo)
        .map(r -> new RefundOrderView(
            refundNo, null, assembler.toApiMoney(r.amount()),
            r.status() != null ? r.status() : RefundOrderStatus.DRAFT,
            r.refundReservationId(), null, r.unknownSince(), null));
  }

  @Override
  public List<RefundOrderView> listRefundsByPayment(long tenantId, String paymentNo) {
    return List.of();
  }

  private static PaymentOrderStatus mapStatus(String raw) {
    if ("SUCCEEDED".equalsIgnoreCase(raw) || "SUCCESS".equalsIgnoreCase(raw)) {
      return PaymentOrderStatus.SUCCESS;
    }
    if ("CLOSED".equalsIgnoreCase(raw)) {
      return PaymentOrderStatus.CLOSED;
    }
    if ("PARTIALLY_REFUNDED".equalsIgnoreCase(raw)) {
      return PaymentOrderStatus.PARTIALLY_REFUNDED;
    }
    if ("REFUNDED".equalsIgnoreCase(raw)) {
      return PaymentOrderStatus.REFUNDED;
    }
    return PaymentOrderStatus.PAYING;
  }
}
