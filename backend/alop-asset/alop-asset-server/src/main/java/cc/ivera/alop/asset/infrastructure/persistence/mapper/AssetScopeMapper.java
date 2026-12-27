package cc.ivera.alop.asset.infrastructure.persistence.mapper;

import cc.ivera.alop.asset.infrastructure.persistence.entity.AssetScopeRowEntity;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** Parameterized MyBatis mapper for cross-service DataScope-filtered asset queries. */
public interface AssetScopeMapper {

  List<AssetScopeRowEntity> listAssetsByScope(
      @Param("tenantId") long tenantId,
      @Param("scopeType") String scopeType,
      @Param("allowedOrgIds") List<Long> allowedOrgIds,
      @Param("allowedTeamIds") List<Long> allowedTeamIds,
      @Param("ownerUserId") long ownerUserId,
      @Param("limit") int limit);
}
