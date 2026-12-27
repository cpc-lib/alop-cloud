package cc.ivera.alop.infra.infrastructure.persistence.mapper;

import cc.ivera.alop.infra.infrastructure.persistence.entity.TenantGeoConfigRowEntity;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Param;

/** MyBatis XML mapper for tenant_geo_config (zero untyped Map usage). */
public interface TenantGeoConfigMapper {

  TenantGeoConfigRowEntity findByTenantId(@Param("tenantId") long tenantId);

  int insert(TenantGeoConfigRowEntity entity);

  int updateCas(
      @Param("tenantId") long tenantId,
      @Param("mode") String mode,
      @Param("provider") String provider,
      @Param("credentialRef") String credentialRef,
      @Param("monthlyQuota") int monthlyQuota,
      @Param("status") String status,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);
}
