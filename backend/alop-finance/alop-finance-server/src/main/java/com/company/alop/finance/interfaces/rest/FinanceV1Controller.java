package com.company.alop.finance.interfaces.rest;

import com.company.alop.finance.application.service.FinanceAllocationService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "FINANCE")
@RequestMapping("/api/admin/v1")
public class FinanceV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final FinanceAllocationService service;

  public FinanceV1Controller(FinanceAllocationService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record AllocateReq(
      long collectionId, int collectionVersion, long receivableId, int receivableVersion,
      BigDecimal amount, String currency) {}

  @RequirePermission("finance:manual-collection")
  @PostMapping({"/finance/allocations", "/collections/{collectionId}/allocations"})
  public ResponseEntity<Map<String, Object>> allocate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable(value = "collectionId", required = false) Long collectionId,
      @RequestBody AllocateReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    long colId = collectionId != null ? collectionId : req.collectionId();
    try {
      long allocId = service.allocateAndPostLedger(actor.tenantId(), colId, req.collectionVersion(),
          req.receivableId(), req.receivableVersion(), req.amount(), req.currency(), actor.userId());
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      body.put("data", Map.of("allocationId", allocId));
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "FINANCE_UNAVAILABLE", "message", "Finance dependency unavailable", "traceId", tid));
    }
  }
}
