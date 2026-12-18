package com.company.alop.search.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.search.application.service.TenantSearchIndexService;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "SEARCH")
@RequestMapping("/api/admin/v1/search")
public class SearchV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final TenantSearchIndexService service;

  public SearchV1Controller(TenantSearchIndexService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @RequirePermission("asset:view")
  @GetMapping
  public ResponseEntity<Map<String, Object>> search(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "docType", required = false) String docType,
      @RequestParam(value = "q", required = false) String q,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "0");
    body.put("message", "success");
    body.put("traceId", tid);
    body.put("data", service.search(actor.tenantId(), docType, q));
    return ResponseEntity.ok(body);
  }
}
