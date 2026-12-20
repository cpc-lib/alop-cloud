package com.company.alop.agreement.interfaces.rest;

import com.company.alop.framework.security.InternalTokenVerifier;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only internal probe reporting whether a tenant has any open agreements,
 * pending agreement changes, or incomplete handovers blocking termination finalization.
 */
@RestController
@RequestMapping("/internal/agreement/v1")
public class AgreementTenantTerminationReadinessController {

  private static final Map<String, String> BLOCKER_QUERIES = Map.of(
      "active_agreements",
      "SELECT COUNT(1) FROM agreement WHERE tenant_id = ? AND status NOT IN ('CLOSED', 'TERMINATED', 'CANCELLED', 'VOID', 'EXPIRED')",
      "open_agreement_changes",
      "SELECT COUNT(1) FROM agreement_change WHERE tenant_id = ? AND status IN ('DRAFT', 'SUBMITTED', 'PENDING_APPROVAL')",
      "open_handovers",
      "SELECT COUNT(1) FROM handover_order WHERE tenant_id = ? AND status NOT IN ('COMPLETED', 'CANCELLED', 'CLOSED')",
      "open_sale_subscriptions",
      "SELECT COUNT(1) FROM sale_subscription WHERE tenant_id = ? AND status IN ('DRAFT', 'DEPOSIT_PENDING', 'ACTIVE')",
      "open_sale_contracts",
      "SELECT COUNT(1) FROM sale_contract WHERE tenant_id = ? AND status NOT IN ('TITLE_TRANSFERRED', 'CANCELLED')",
      "unknown_sale_filings",
      "SELECT COUNT(1) FROM sale_online_filing WHERE tenant_id = ? AND status IN ('SUBMITTING', 'UNKNOWN')",
      "open_sale_cancellations",
      "SELECT COUNT(1) FROM sale_cancellation WHERE tenant_id = ? AND status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'EXECUTING')");

  private final DataSource dataSource;
  private final InternalTokenVerifier tokenVerifier;

  @Autowired
  public AgreementTenantTerminationReadinessController(
      DataSource dataSource,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
  }

  @GetMapping("/tenant-termination-readiness")
  public ResponseEntity<Map<String, Object>> check(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam(value = "tenantId", defaultValue = "0") long tenantId) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INTERNAL_AUTH_NOT_CONFIGURED", "message", "Internal auth token is not configured"));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("code", "INTERNAL_ACCESS_DENIED", "message", "Invalid internal auth token"));
    }
    if (tenantId <= 0) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_TENANT_ID", "message", "tenantId must be positive"));
    }
    try (Connection conn = dataSource.getConnection()) {
      List<String> blockers = new ArrayList<>();
      for (Map.Entry<String, String> entry : BLOCKER_QUERIES.entrySet()) {
        if (countRows(conn, entry.getValue(), tenantId) > 0) {
          blockers.add(entry.getKey());
        }
      }
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("service", "alop-agreement");
      body.put("tenantId", tenantId);
      body.put("ready", blockers.isEmpty());
      body.put("blockers", blockers);
      return ResponseEntity.ok(body);
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "READINESS_CHECK_UNAVAILABLE", "message", "Agreement readiness probe unavailable"));
    }
  }

  private static long countRows(Connection conn, String sql, long tenantId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong(1) : 0L;
      }
    }
  }
}
