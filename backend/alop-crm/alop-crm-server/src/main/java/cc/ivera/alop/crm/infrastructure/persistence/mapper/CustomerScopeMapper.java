package cc.ivera.alop.crm.infrastructure.persistence.mapper;

import cc.ivera.alop.crm.infrastructure.persistence.entity.CustomerScopeRowEntity;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** Parameterized MyBatis mapper for cross-service DataScope-filtered customer queries. */
public interface CustomerScopeMapper {

  List<CustomerScopeRowEntity> listCustomersByScope(
      @Param("tenantId") long tenantId,
      @Param("scopeType") String scopeType,
      @Param("allowedOrgIds") List<Long> allowedOrgIds,
      @Param("allowedTeamIds") List<Long> allowedTeamIds,
      @Param("ownerUserId") long ownerUserId,
      @Param("limit") int limit);
}
