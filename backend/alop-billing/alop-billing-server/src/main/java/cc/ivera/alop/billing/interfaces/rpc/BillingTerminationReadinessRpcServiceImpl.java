package cc.ivera.alop.billing.interfaces.rpc;

import cc.ivera.alop.billing.infrastructure.persistence.mapper.BillingMapper;
import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

@DubboService(version = "1.0.0", group = TenantTerminationReadinessRpcService.GROUP_BILLING)
public class BillingTerminationReadinessRpcServiceImpl implements TenantTerminationReadinessRpcService {

  private final SqlSessionFactory sqlSessionFactory;

  public BillingTerminationReadinessRpcServiceImpl(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public TerminationReadinessReply checkReadiness(long tenantId) {
    if (tenantId <= 0) {
      return TerminationReadinessReply.failure("alop-billing", tenantId, "INVALID_TENANT_ID", "tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<String> blockers = new ArrayList<>();
      if (session.getMapper(BillingMapper.class).countOpenBills(tenantId) > 0) {
        blockers.add("open_bills");
      }
      return TerminationReadinessReply.blocked("alop-billing", tenantId, blockers);
    } catch (RuntimeException ex) {
      return TerminationReadinessReply.failure(
          "alop-billing", tenantId, "READINESS_CHECK_UNAVAILABLE", "Billing readiness probe unavailable");
    }
  }
}
