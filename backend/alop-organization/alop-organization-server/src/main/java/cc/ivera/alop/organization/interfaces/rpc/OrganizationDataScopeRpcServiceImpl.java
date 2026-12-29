package cc.ivera.alop.organization.interfaces.rpc;

import cc.ivera.alop.organization.api.rpc.OrganizationDataScopeRpcService;
import cc.ivera.alop.organization.application.service.OrganizationDataScopeService;
import cc.ivera.alop.organization.domain.policy.DataScopeType;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Dubbo 3 Triple provider exposing {@link OrganizationDataScopeRpcService} for cross-service
 * row-level DataScope target resolution. Auth and tenant header checks are enforced fail-closed
 * upstream by {@code AlopDubboProviderAuthFilter}.
 */
@DubboService(version = "1.0.0", group = "alop")
public class OrganizationDataScopeRpcServiceImpl implements OrganizationDataScopeRpcService {

  private final OrganizationDataScopeService service;
  private final Clock clock;

  @Autowired
  public OrganizationDataScopeRpcServiceImpl(OrganizationDataScopeService service) {
    this(service, Clock.systemUTC());
  }

  OrganizationDataScopeRpcServiceImpl(OrganizationDataScopeService service, Clock clock) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public DataScopeResolveReply resolveDataScope(DataScopeResolveRequest req) {
    if (req == null || req.tenantId() <= 0 || req.scopeType() == null || req.scopeType().isBlank()) {
      return DataScopeResolveReply.failure("INVALID_REQUEST", "tenantId and scopeType are required");
    }
    DataScopeType scopeType;
    try {
      scopeType = DataScopeType.valueOf(req.scopeType().trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      return DataScopeResolveReply.failure("INVALID_REQUEST", "Unsupported scopeType");
    }
    try {
      OrganizationDataScopeService.ResolvedScope resolved = service.resolveScopeTargets(
          req.tenantId(), req.membershipId(), req.orgId(), scopeType, clock.instant());
      return DataScopeResolveReply.success(resolved.allowedOrgIds(), resolved.allowedTeamIds());
    } catch (SQLException | RuntimeException ex) {
      return DataScopeResolveReply.failure("ORGANIZATION_UNAVAILABLE", "DataScope resolution unavailable");
    }
  }
}
