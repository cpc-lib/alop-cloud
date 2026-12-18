package com.company.alop.ownersettlement.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.ownersettlement.application.service.OwnerSettlementService;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "OWNER_SETTLEMENT")
@RequestMapping("/api/admin/v1/owner-settlements")
public class OwnerSettlementV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final OwnerSettlementService service;

  public OwnerSettlementV1Controller(OwnerSettlementService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @RequirePermission("owner:settlement:approve")
  @PostMapping("/{batchId}/approve")
  public ResponseEntity<Map<String, Object>> approve(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("batchId") long batchId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      service.approveBatch(actor.tenantId(), batchId, version);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      body.put("data", Map.of("batchId", batchId, "status", "APPROVED"));
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "OWNER_SETTLEMENT_UNAVAILABLE", "message", "Owner settlement dependency unavailable", "traceId", tid));
    }
  }
}
