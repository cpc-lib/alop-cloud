package cc.ivera.alop.billing.infrastructure.persistence.mapper;

import cc.ivera.alop.billing.infrastructure.persistence.entity.BillScopeRowEntity;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** Parameterized MyBatis mapper for cross-service DataScope-filtered bill queries. */
public interface BillScopeMapper {

  List<BillScopeRowEntity> listBillsByScope(
      @Param("tenantId") long tenantId,
      @Param("scopeType") String scopeType,
      @Param("allowedOrgIds") List<Long> allowedOrgIds,
      @Param("limit") int limit);
}
