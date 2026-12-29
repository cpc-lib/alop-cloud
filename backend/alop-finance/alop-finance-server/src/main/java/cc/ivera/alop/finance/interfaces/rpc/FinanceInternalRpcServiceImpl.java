package cc.ivera.alop.finance.interfaces.rpc;

import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.finance.application.service.FinanceAllocationService;
import cc.ivera.alop.finance.application.service.FinanceEnterpriseService;
import cc.ivera.alop.finance.application.service.ReconciliationCenterService;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.sql.SQLException;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;

/**
 * Dubbo 3 Triple provider exposing {@link FinanceInternalRpcService} over {@code alop-finance}.
 */
@DubboService(version = "1.0.0", group = "alop")
public class FinanceInternalRpcServiceImpl implements FinanceInternalRpcService {

  private final FinanceAllocationService allocationService;
  private final ReconciliationCenterService reconciliationCenterService;
  private final FinanceEnterpriseService enterpriseService;

  public FinanceInternalRpcServiceImpl(
      FinanceAllocationService allocationService,
      ReconciliationCenterService reconciliationCenterService,
      FinanceEnterpriseService enterpriseService) {
    this.allocationService = Objects.requireNonNull(allocationService, "allocationService must not be null");
    this.reconciliationCenterService = Objects.requireNonNull(
        reconciliationCenterService, "reconciliationCenterService must not be null");
    this.enterpriseService = Objects.requireNonNull(enterpriseService, "enterpriseService must not be null");
  }

  @Override
  public InvoiceQuotaReply reserveInvoiceQuota(InvoiceQuotaReserveRequest req) {
    if (req == null || req.tenantId() <= 0) {
      return InvoiceQuotaReply.failure(400, "INVALID_ARGUMENT", "tenantId is required");
    }
    try {
      FinanceAllocationService.InvoiceQuotaReservationView view = allocationService.reserveInvoiceQuota(
          req.tenantId(), req.invoiceApplicationId(), req.allocationId(), req.amount());
      return InvoiceQuotaReply.success(
          view.id(), view.allocationId(), view.invoiceApplicationId(), view.reservedAmount(), view.status());
    } catch (BusinessException ex) {
      return InvoiceQuotaReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return InvoiceQuotaReply.failure(400, "INVALID_ARGUMENT", ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return InvoiceQuotaReply.failure(503, "FINANCE_UNAVAILABLE", "Finance dependency unavailable");
    }
  }

  @Override
  public InvoiceQuotaReply releaseInvoiceQuota(long tenantId, long invoiceApplicationId) {
    if (tenantId <= 0 || invoiceApplicationId <= 0) {
      return InvoiceQuotaReply.failure(400, "INVALID_ARGUMENT", "tenantId and invoiceApplicationId must be positive");
    }
    try {
      FinanceAllocationService.InvoiceQuotaReservationView view =
          allocationService.releaseInvoiceQuota(tenantId, invoiceApplicationId);
      if (view == null) {
        return InvoiceQuotaReply.success(0L, 0L, invoiceApplicationId, null, "RELEASED");
      }
      return InvoiceQuotaReply.success(
          view.id(), view.allocationId(), view.invoiceApplicationId(), view.reservedAmount(), view.status());
    } catch (BusinessException ex) {
      return InvoiceQuotaReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return InvoiceQuotaReply.failure(503, "FINANCE_UNAVAILABLE", "Finance dependency unavailable");
    }
  }

  @Override
  public AgreementCloseReadinessReply checkAgreementCloseReadiness(long tenantId, long agreementId) {
    if (tenantId <= 0 || agreementId <= 0) {
      return AgreementCloseReadinessReply.failure(400, "INVALID_ARGUMENT", "tenantId and agreementId must be positive");
    }
    try {
      ReconciliationCenterService.AgreementCloseReadiness readiness =
          reconciliationCenterService.checkAgreementCloseReadiness(tenantId, agreementId);
      return AgreementCloseReadinessReply.success(
          readiness.tenantId(),
          readiness.agreementId(),
          readiness.ready(),
          readiness.openReceivableCount(),
          readiness.openCriticalReconciliationCount(),
          readiness.blockers());
    } catch (BusinessException ex) {
      return AgreementCloseReadinessReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (RuntimeException ex) {
      return AgreementCloseReadinessReply.failure(503, "FINANCE_UNAVAILABLE", "Finance close-readiness check unavailable");
    }
  }

  @Override
  public DepositWithdrawSyncReply syncDepositWithdrawStatus(DepositWithdrawSyncRequest req) {
    if (req == null || req.tenantId() <= 0) {
      return DepositWithdrawSyncReply.failure(400, "INVALID_ARGUMENT", "tenantId is required");
    }
    try {
      FinanceEnterpriseService.WithdrawStatusSyncResult res = enterpriseService.applyDepositWithdrawStatus(
          req.tenantId(), req.depositAccountId(), req.withdrawId(), req.withdrawNo(),
          req.status(), req.amount(), req.currency(), req.providerBillNo(),
          req.failReason(), req.reviewerId());
      return DepositWithdrawSyncReply.success(
          res.depositAccountId(), res.withdrawNo(), res.depositStatus(),
          res.recordedTxType(), res.idempotentReplay());
    } catch (BusinessException ex) {
      return DepositWithdrawSyncReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return DepositWithdrawSyncReply.failure(400, "INVALID_ARGUMENT", ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return DepositWithdrawSyncReply.failure(503, "FINANCE_UNAVAILABLE", "Finance withdraw-status sync unavailable");
    }
  }

  @Override
  public RefundReservationReply reserveRefundAmount(RefundReservationRequest req) {
    if (req == null || req.tenantId() <= 0 || req.refundRequestId() == null || req.refundRequestId().isBlank()) {
      return RefundReservationReply.failure(400, "INVALID_ARGUMENT", "tenantId and refundRequestId are required");
    }
    try {
      FinanceAllocationService.RefundReservationView view = allocationService.reserveRefundAmount(
          req.tenantId(), req.refundRequestId(), req.paymentOrderId(), 0L, 0L,
          req.amount(), req.currency(), null);
      return RefundReservationReply.success(
          view.reservationNo(), view.reservedAmount(), view.currency(), view.status());
    } catch (BusinessException ex) {
      return RefundReservationReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return RefundReservationReply.failure(400, "INVALID_ARGUMENT", ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return RefundReservationReply.failure(503, "FINANCE_UNAVAILABLE", "Finance refund reservation unavailable");
    }
  }

  @Override
  public RefundReservationReply confirmRefundReservation(ConfirmRefundReservationRequest req) {
    if (req == null || req.tenantId() <= 0 || req.reservationNo() == null || req.reservationNo().isBlank()) {
      return RefundReservationReply.failure(400, "INVALID_ARGUMENT", "tenantId and reservationNo are required");
    }
    try {
      FinanceAllocationService.RefundReservationView view = req.amount() == null
          ? allocationService.confirmFullRefundReservation(req.tenantId(), req.reservationNo())
          : allocationService.confirmRefundReservation(req.tenantId(), req.reservationNo(), req.amount());
      return RefundReservationReply.success(
          view.reservationNo(), view.reservedAmount(), view.currency(), view.status());
    } catch (BusinessException ex) {
      return RefundReservationReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return RefundReservationReply.failure(400, "INVALID_ARGUMENT", ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return RefundReservationReply.failure(503, "FINANCE_UNAVAILABLE", "Finance refund confirm unavailable");
    }
  }

  @Override
  public RefundReservationReply releaseRefundReservation(ReleaseRefundReservationRequest req) {
    if (req == null || req.tenantId() <= 0 || req.reservationNo() == null || req.reservationNo().isBlank()) {
      return RefundReservationReply.failure(400, "INVALID_ARGUMENT", "tenantId and reservationNo are required");
    }
    try {
      FinanceAllocationService.RefundReservationView view =
          allocationService.releaseRefundReservation(req.tenantId(), req.reservationNo());
      return RefundReservationReply.success(
          view.reservationNo(), view.reservedAmount(), view.currency(), view.status());
    } catch (BusinessException ex) {
      return RefundReservationReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return RefundReservationReply.failure(400, "INVALID_ARGUMENT", ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return RefundReservationReply.failure(503, "FINANCE_UNAVAILABLE", "Finance refund release unavailable");
    }
  }
}
