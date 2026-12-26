package cc.ivera.alop.tenant.infrastructure.persistence.mapper;

import cc.ivera.alop.tenant.infrastructure.persistence.entity.IdempotencyRecordEntity;
import cc.ivera.alop.tenant.infrastructure.persistence.entity.SupportSessionEntity;
import cc.ivera.alop.tenant.infrastructure.persistence.entity.TenantRouteRowEntity;
import cc.ivera.alop.tenant.infrastructure.persistence.entity.TenantRowEntity;
import java.sql.Timestamp;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for the tenant service schema. */
public interface TenantMapper {

  TenantRowEntity findTenantById(@Param("id") long tenantId);

  int insertTenant(
      @Param("id") long id,
      @Param("tenantCreateRequestId") String tenantCreateRequestId,
      @Param("tenantCode") String tenantCode,
      @Param("tenantName") String tenantName,
      @Param("tenantType") String tenantType,
      @Param("status") String status,
      @Param("packageId") Long packageId,
      @Param("timezone") String timezone,
      @Param("currency") String currency);

  int updateTenantLifecycle(
      @Param("id") long id,
      @Param("status") String status,
      @Param("expectedVersion") long expectedVersion);

  int compareAndUpdateTenantLifecycle(
      @Param("id") long id,
      @Param("status") String status,
      @Param("expectedStatus") String expectedStatus,
      @Param("expectedVersion") long expectedVersion,
      @Param("updatedBy") long updatedBy);

  Long findActiveTenantPackageIdByCode(@Param("packageCode") String packageCode);

  int insertIdempotencyPending(
      @Param("id") long id,
      @Param("idempotencyKey") String idempotencyKey,
      @Param("requestHash") String requestHash);

  IdempotencyRecordEntity findIdempotencyByKey(@Param("idempotencyKey") String idempotencyKey);

  int completeIdempotency(
      @Param("idempotencyKey") String idempotencyKey,
      @Param("requestHash") String requestHash,
      @Param("responseCode") String responseCode,
      @Param("responseBody") String responseBody);

  Integer findTenantQuotaExists(@Param("tenantId") long tenantId);

  int insertTenantQuota(@Param("id") long id, @Param("tenantId") long tenantId);

  Integer findTenantFeatureEnabled(
      @Param("tenantId") long tenantId, @Param("featureKey") String featureKey);

  int insertTenantFeature(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("featureKey") String featureKey);

  int enableTenantFeature(
      @Param("tenantId") long tenantId, @Param("featureKey") String featureKey);

  TenantRouteRowEntity findTenantRoute(@Param("tenantId") long tenantId);

  int insertTenantRoute(
      @Param("tenantId") long tenantId,
      @Param("routeType") String routeType,
      @Param("datasourceKey") String datasourceKey,
      @Param("schemaName") String schemaName,
      @Param("region") String region,
      @Param("storageNamespace") String storageNamespace,
      @Param("searchNamespace") String searchNamespace,
      @Param("status") String status);

  String findTenantPackageCapability(@Param("packageId") long packageId);

  int insertProvisioningFailureTask(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("eventId") String eventId,
      @Param("traceId") String traceId,
      @Param("errorCode") String errorCode);

  TenantRowEntity findTenantStatusRow(@Param("tenantId") long tenantId);

  List<TenantRowEntity> findTenantDirectoryByIds(@Param("ids") List<Long> tenantIds);

  int insertSupportSession(
      @Param("id") long id,
      @Param("platformUserId") long platformUserId,
      @Param("tenantId") long tenantId,
      @Param("reason") String reason,
      @Param("permissionsJson") String permissionsJson,
      @Param("startTime") Timestamp startTime,
      @Param("expireTime") Timestamp expireTime,
      @Param("createdAt") Timestamp createdAt);

  SupportSessionEntity findSupportSessionById(@Param("id") long id);

  int revokeSupportSession(@Param("id") long id);

  List<TenantRowEntity> findOverdueActiveTenants(
      @Param("now") Timestamp now, @Param("limit") int limit);

  int expireTenantCas(
      @Param("now") Timestamp now,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion);
}
