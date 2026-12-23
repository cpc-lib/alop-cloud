package com.company.alop.finance.interfaces.internal;

import com.company.alop.finance.application.command.FinanceCommandHandler;
import com.company.alop.finance.application.command.FinanceCommands;
import com.company.alop.finance.application.query.FinanceQueries;
import com.company.alop.finance.application.query.FinanceQueryHandler;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal mTLS finance endpoints for receivables and refund reservation lifecycle. */
@RestController
@RequestMapping("/internal/finance/v1")
public class FinanceInternalController {

  private final FinanceQueryHandler queryHandler;
  private final FinanceCommandHandler commandHandler;

  public FinanceInternalController(
      FinanceQueryHandler queryHandler, FinanceCommandHandler commandHandler) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
    this.commandHandler = Objects.requireNonNull(commandHandler, "commandHandler must not be null");
  }

  public record ReserveRefundReq(
      String reservationNo, String refundRequestId, long paymentOrderId,
      long originalPaymentTransactionId, long customerId, String currency,
      BigDecimal requestedAmount, BigDecimal reservedAmount, List<TargetReq> targets) {
    public record TargetReq(String targetType, long targetId, BigDecimal reservedAmount) {}
  }

  public record ConfirmRefundReq(BigDecimal amount) {}

  @GetMapping("/receivables/{receivableId}")
  public ResponseEntity<Map<String, Object>> getReceivable(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("receivableId") long receivableId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.findReceivable(tenantId, receivableId)
        .orElseThrow(() -> new BusinessException(
            com.company.alop.finance.domain.model.FinanceErrors.NOT_FOUND)));
  }

  @GetMapping("/customers/{customerId}/finance-360")
  public ResponseEntity<Map<String, Object>> getFinance360(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("customerId") long customerId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.finance360(
        new FinanceQueries.Finance360Query(tenantId, customerId)));
  }

  @PostMapping("/refund-reservations")
  public ResponseEntity<Map<String, Object>> reserveRefund(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @RequestBody ReserveRefundReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    List<FinanceCommands.ReserveRefundCommand.Target> targets = req.targets() == null ? List.of()
        : req.targets().stream().map(t -> new FinanceCommands.ReserveRefundCommand.Target(
            t.targetType(), t.targetId(), t.reservedAmount())).toList();
    return execute(traceId, () -> commandHandler.reserveRefund(new FinanceCommands.ReserveRefundCommand(
        tenantId, req.reservationNo(), req.refundRequestId(), req.paymentOrderId(),
        req.originalPaymentTransactionId(), req.customerId(), req.currency(),
        req.requestedAmount(), req.reservedAmount(), null, targets)));
  }

  @PostMapping("/refund-reservations/{reservationNo}/confirm")
  public ResponseEntity<Map<String, Object>> confirmRefund(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationNo") String reservationNo,
      @RequestBody ConfirmRefundReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> commandHandler.confirmRefund(
        new FinanceCommands.ConfirmRefundCommand(tenantId, reservationNo, req.amount())));
  }

  @PostMapping("/refund-reservations/{reservationNo}/release")
  public ResponseEntity<Map<String, Object>> releaseRefund(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("reservationNo") String reservationNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> commandHandler.releaseRefund(
        new FinanceCommands.ReleaseRefundCommand(tenantId, reservationNo)));
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, Action<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      if (data != null) body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "FINANCE_UNAVAILABLE", "message", "Finance dependency unavailable", "traceId", tid));
    }
  }
}
