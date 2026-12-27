package cc.ivera.alop.billing.interfaces.rest;

import cc.ivera.alop.billing.infrastructure.persistence.entity.BillScopeRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.mapper.BillScopeMapper;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.DataScopeContext;
import cc.ivera.alop.framework.datascope.DataScopeTargetResolver;
import cc.ivera.alop.framework.datascope.DataScopeType;
import cc.ivera.alop.framework.datascope.PermissionDataScopeInterceptor;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cross-service DataScope-filtered bill list endpoint calling {@code alop-organization} via
 * {@link DataScopeTargetResolver} (merging primary + secondary/concurrent departments).
 */
@RestController
@RequestMapping("/api/admin/v1")
@DataScope(resourceType = "BILL")
public class BillingDataScopeController {

  private final SqlSessionFactory sqlSessionFactory;
  private final DataScopeTargetResolver targetResolver;

  public BillingDataScopeController(SqlSessionFactory sqlSessionFactory, DataScopeTargetResolver targetResolver) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.targetResolver = Objects.requireNonNull(targetResolver, "targetResolver must not be null");
  }

  public record ScopedBillView(
      long id, String billNo, long agreementId, long customerId,
      BigDecimal payableAmount, LocalDate dueDate, String status, Long orgId) {}

  public record ScopedBillListResponse(
      String effectiveScope, List<Long> allowedOrgIds, List<Long> allowedTeamIds, List<ScopedBillView> items) {}

  @RequirePermission("billing:property-fee:manage")
  @GetMapping("/bills")
  public ResponseEntity<ApiEnvelope<ScopedBillListResponse>> listBills(
      @RequestAttribute(PermissionDataScopeInterceptor.TENANT_CONTEXT_ATTRIBUTE) TenantContext actor,
      @RequestAttribute(value = PermissionDataScopeInterceptor.DATA_SCOPE_CONTEXT_ATTRIBUTE, required = false)
      DataScopeContext dsCtx,
      @RequestParam(value = "limit", defaultValue = "100") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    int safeLimit = Math.min(Math.max(limit, 1), 200);
    DataScopeContext ctx = dsCtx != null
        ? dsCtx
        : new DataScopeContext(actor.tenantId(), actor.membershipId(), actor.userId(), null, DataScopeType.SELF, "BILL", java.util.Set.of());
    DataScopeTargetResolver.ResolvedTargets targets =
        (ctx.scopeType() == DataScopeType.ALL || ctx.scopeType() == DataScopeType.SELF)
            ? DataScopeTargetResolver.ResolvedTargets.empty()
            : targetResolver.resolve(ctx);

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<BillScopeRowEntity> rows = session.getMapper(BillScopeMapper.class).listBillsByScope(
          actor.tenantId(),
          ctx.scopeType().name(),
          targets.allowedOrgIds(),
          safeLimit);
      List<ScopedBillView> views = rows.stream()
          .map(r -> new ScopedBillView(
              r.getId(), r.getBillNo(), r.getAgreementId(), r.getCustomerId(),
              r.getPayableAmount(), r.getDueDate(), r.getStatus(), r.getOrgId()))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(
          new ScopedBillListResponse(
              ctx.scopeType().name(), targets.allowedOrgIds(), targets.allowedTeamIds(), views),
          tid));
    }
  }
}
