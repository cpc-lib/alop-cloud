package cc.ivera.alop.organization.interfaces.rest;

import cc.ivera.alop.organization.application.service.OrganizationDataScopeService;
import cc.ivera.alop.organization.domain.policy.DataScopeType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal service-to-service endpoint resolving {@code ORG_ONLY}/{@code ORG_AND_SUB}/{@code TEAM}
 * target IDs for microservice-safe row-level DataScope SQL filtering.
 * Protected fail-closed by constant-time {@code X-Internal-Token} verification.
 */
@RestController
@RequestMapping("/internal/organization/v1")
public class OrganizationInternalController {

  public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

  private final OrganizationDataScopeService service;
  private final String internalAuthToken;
  private final Clock clock;

  @Autowired
  public OrganizationInternalController(
      OrganizationDataScopeService service,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this(service, internalAuthToken, Clock.systemUTC());
  }

  OrganizationInternalController(
      OrganizationDataScopeService service, String internalAuthToken, Clock clock) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record ResolveDataScopeRequest(long tenantId, long membershipId, Long orgId, String scopeType) {}

  public record ResolveDataScopeResponse(
      List<Long> allowedOrgIds, List<Long> allowedTeamIds, String code, String message) {
    static ResolveDataScopeResponse error(String code, String message) {
      return new ResolveDataScopeResponse(null, null, code, message);
    }
  }

  @PostMapping("/data-scope/resolve")
  public ResponseEntity<ResolveDataScopeResponse> resolveDataScope(
      @RequestHeader(value = INTERNAL_TOKEN_HEADER, required = false) String token,
      @RequestBody(required = false) ResolveDataScopeRequest req) {
    if (internalAuthToken.isEmpty()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ResolveDataScopeResponse.error("INTERNAL_AUTH_NOT_CONFIGURED",
              "Internal auth token is not configured"));
    }
    if (token == null || !MessageDigest.isEqual(
        internalAuthToken.getBytes(StandardCharsets.UTF_8),
        token.trim().getBytes(StandardCharsets.UTF_8))) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(ResolveDataScopeResponse.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token"));
    }
    if (req == null || req.tenantId() <= 0 || req.scopeType() == null || req.scopeType().isBlank()) {
      return ResponseEntity.badRequest()
          .body(ResolveDataScopeResponse.error("INVALID_REQUEST", "tenantId and scopeType are required"));
    }
    DataScopeType scopeType;
    try {
      scopeType = DataScopeType.valueOf(req.scopeType().trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ResolveDataScopeResponse.error("INVALID_REQUEST", "Unsupported scopeType"));
    }
    try {
      OrganizationDataScopeService.ResolvedScope resolved = service.resolveScopeTargets(
          req.tenantId(), req.membershipId(), req.orgId(), scopeType, clock.instant());
      return ResponseEntity.ok(new ResolveDataScopeResponse(
          resolved.allowedOrgIds(),
          resolved.allowedTeamIds(),
          null,
          null));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ResolveDataScopeResponse.error("ORGANIZATION_UNAVAILABLE", "DataScope resolution unavailable"));
    }
  }
}
