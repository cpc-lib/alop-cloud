package com.company.alop.crm.interfaces.internal;

import com.company.alop.crm.application.query.CrmQueries;
import com.company.alop.crm.application.query.CrmQueryHandler;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal mTLS CRM read endpoints. */
@RestController
@RequestMapping("/internal/crm/v1")
public class CrmInternalController {

  private final CrmQueryHandler queryHandler;

  public CrmInternalController(CrmQueryHandler queryHandler) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
  }

  @GetMapping("/customers/{customerId}")
  public ResponseEntity<Map<String, Object>> getCustomer(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("customerId") long customerId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getCustomer(
        new CrmQueries.GetCustomerQuery(tenantId, customerId))
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND)));
  }

  @GetMapping("/customers/{customerId}/360")
  public ResponseEntity<Map<String, Object>> getCustomer360(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("customerId") long customerId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getCustomer360(
        new CrmQueries.Customer360Query(tenantId, customerId)));
  }

  @GetMapping("/quotations/{quotationId}")
  public ResponseEntity<Map<String, Object>> getQuotation(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("quotationId") long quotationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getQuotation(
        new CrmQueries.GetQuotationQuery(tenantId, quotationId))
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND)));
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
      if (data != null) {
        body.put("data", data);
      }
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CRM_UNAVAILABLE",
              "message", "CRM dependency unavailable", "traceId", tid));
    }
  }
}
