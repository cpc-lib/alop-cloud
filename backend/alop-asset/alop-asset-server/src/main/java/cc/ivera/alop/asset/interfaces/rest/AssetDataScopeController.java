package cc.ivera.alop.asset.interfaces.rest;

import cc.ivera.alop.asset.infrastructure.persistence.entity.AssetScopeRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetScopeMapper;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.DataScopeContext;
import cc.ivera.alop.framework.datascope.DataScopeTargetResolver;
import cc.ivera.alop.framework.datascope.DataScopeType;
import cc.ivera.alop.framework.datascope.PermissionDataScopeInterceptor;
import cc.ivera.alop.framework.datascope.RequirePermission;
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
 * Cross-service DataScope-filtered asset list endpoint calling {@code alop-organization} via
 * {@link DataScopeTargetResolver} (merging primary + secondary/concurrent departments).
 */
@RestController
@RequestMapping("/api/admin/v1")
@DataScope(resourceType = "ASSET")
public class AssetDataScopeController {

  private final SqlSessionFactory sqlSessionFactory;
  private final DataScopeTargetResolver targetResolver;

  public AssetDataScopeController(SqlSessionFactory sqlSessionFactory, DataScopeTargetResolver targetResolver) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.targetResolver = Objects.requireNonNull(targetResolver, "targetResolver must not be null");
  }

  public record ScopedAssetView(
      long id, String assetCode, String assetName, String assetType,
      String cityCode, String status, Long orgId, Long managementTeamId, Long createdBy) {}

  public record ScopedAssetListResponse(
      String effectiveScope, List<Long> allowedOrgIds, List<Long> allowedTeamIds, List<ScopedAssetView> items) {}

  @RequirePermission("asset:view")
  @GetMapping("/assets")
  public ResponseEntity<ApiEnvelope<ScopedAssetListResponse>> listAssets(
      @RequestAttribute(PermissionDataScopeInterceptor.TENANT_CONTEXT_ATTRIBUTE) TenantContext actor,
      @RequestAttribute(value = PermissionDataScopeInterceptor.DATA_SCOPE_CONTEXT_ATTRIBUTE, required = false)
      DataScopeContext dsCtx,
      @RequestParam(value = "limit", defaultValue = "100") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    int safeLimit = Math.min(Math.max(limit, 1), 200);
    DataScopeContext ctx = dsCtx != null
        ? dsCtx
        : new DataScopeContext(actor.tenantId(), actor.membershipId(), actor.userId(), null, DataScopeType.SELF, "ASSET", java.util.Set.of());
    DataScopeTargetResolver.ResolvedTargets targets =
        (ctx.scopeType() == DataScopeType.ALL || ctx.scopeType() == DataScopeType.SELF)
            ? DataScopeTargetResolver.ResolvedTargets.empty()
            : targetResolver.resolve(ctx);

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<AssetScopeRowEntity> rows = session.getMapper(AssetScopeMapper.class).listAssetsByScope(
          actor.tenantId(),
          ctx.scopeType().name(),
          targets.allowedOrgIds(),
          targets.allowedTeamIds(),
          actor.userId(),
          safeLimit);
      List<ScopedAssetView> views = rows.stream()
          .map(r -> new ScopedAssetView(
              r.getId(), r.getAssetCode(), r.getAssetName(), r.getAssetType(),
              r.getCityCode(), r.getStatus(), r.getOrgId(), r.getManagementTeamId(), r.getCreatedBy()))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(
          new ScopedAssetListResponse(
              ctx.scopeType().name(), targets.allowedOrgIds(), targets.allowedTeamIds(), views),
          tid));
    }
  }
}
