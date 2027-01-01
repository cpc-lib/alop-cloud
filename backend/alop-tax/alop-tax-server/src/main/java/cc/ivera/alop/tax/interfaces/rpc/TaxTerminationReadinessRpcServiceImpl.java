package cc.ivera.alop.tax.interfaces.rpc;

import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import cc.ivera.alop.tax.infrastructure.persistence.mapper.TaxMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

@DubboService(version = "1.0.0", group = TenantTerminationReadinessRpcService.GROUP_TAX)
public class TaxTerminationReadinessRpcServiceImpl implements TenantTerminationReadinessRpcService {

  private final SqlSessionFactory sqlSessionFactory;

  public TaxTerminationReadinessRpcServiceImpl(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public TerminationReadinessReply checkReadiness(long tenantId) {
    if (tenantId <= 0) {
      return TerminationReadinessReply.failure("alop-tax", tenantId, "INVALID_TENANT_ID", "tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<String> blockers = new ArrayList<>();
      if (session.getMapper(TaxMapper.class).countActiveTenantTaxRules(tenantId) > 0) {
        blockers.add("active_tenant_tax_rules");
      }
      return TerminationReadinessReply.blocked("alop-tax", tenantId, blockers);
    } catch (RuntimeException ex) {
      return TerminationReadinessReply.failure(
          "alop-tax", tenantId, "READINESS_CHECK_UNAVAILABLE", "Tax readiness probe unavailable");
    }
  }
}
