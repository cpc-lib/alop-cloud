package cc.ivera.alop.crm.interfaces.internal;

import cc.ivera.alop.crm.api.dto.Customer360Dto;
import cc.ivera.alop.crm.api.dto.CustomerDto;
import cc.ivera.alop.crm.api.dto.QuotationDto;
import cc.ivera.alop.crm.application.query.CrmQueries;
import cc.ivera.alop.crm.application.query.CrmQueryHandler;
import cc.ivera.alop.crm.domain.model.CrmErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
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
  public ResponseEntity<ApiEnvelope<CustomerDto>> getCustomer(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("customerId") long customerId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getCustomer(
        new CrmQueries.GetCustomerQuery(tenantId, customerId))
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND)));
  }

  @GetMapping("/customers/{customerId}/360")
  public ResponseEntity<ApiEnvelope<Customer360Dto>> getCustomer360(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("customerId") long customerId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getCustomer360(
        new CrmQueries.Customer360Query(tenantId, customerId)));
  }

  @GetMapping("/quotations/{quotationId}")
  public ResponseEntity<ApiEnvelope<QuotationDto>> getQuotation(
      @RequestHeader("X-Tenant-Id") long tenantId,
      @PathVariable("quotationId") long quotationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> queryHandler.getQuotation(
        new CrmQueries.GetQuotationQuery(tenantId, quotationId))
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND)));
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, Action<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("CRM_UNAVAILABLE", "CRM dependency unavailable", tid));
    }
  }
}
