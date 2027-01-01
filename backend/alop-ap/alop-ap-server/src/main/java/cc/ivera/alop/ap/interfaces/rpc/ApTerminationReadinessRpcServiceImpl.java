package cc.ivera.alop.ap.interfaces.rpc;

import cc.ivera.alop.ap.infrastructure.persistence.mapper.ApMapper;
import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

@DubboService(version = "1.0.0", group = TenantTerminationReadinessRpcService.GROUP_AP)
public class ApTerminationReadinessRpcServiceImpl implements TenantTerminationReadinessRpcService {

  private final SqlSessionFactory sqlSessionFactory;

  public ApTerminationReadinessRpcServiceImpl(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public TerminationReadinessReply checkReadiness(long tenantId) {
    if (tenantId <= 0) {
      return TerminationReadinessReply.failure("alop-ap", tenantId, "INVALID_TENANT_ID", "tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ApMapper mapper = session.getMapper(ApMapper.class);
      List<String> blockers = new ArrayList<>();
      if (mapper.countOpenPayables(tenantId) > 0) {
        blockers.add("open_payables");
      }
      if (mapper.countOpenPaymentRequests(tenantId) > 0) {
        blockers.add("open_payment_requests");
      }
      return TerminationReadinessReply.blocked("alop-ap", tenantId, blockers);
    } catch (RuntimeException ex) {
      return TerminationReadinessReply.failure(
          "alop-ap", tenantId, "READINESS_CHECK_UNAVAILABLE", "AP readiness probe unavailable");
    }
  }
}
