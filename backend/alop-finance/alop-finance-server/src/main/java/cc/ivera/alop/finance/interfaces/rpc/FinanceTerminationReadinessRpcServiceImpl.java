package cc.ivera.alop.finance.interfaces.rpc;

import cc.ivera.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

@DubboService(version = "1.0.0", group = TenantTerminationReadinessRpcService.GROUP_FINANCE)
public class FinanceTerminationReadinessRpcServiceImpl implements TenantTerminationReadinessRpcService {

  private final SqlSessionFactory sqlSessionFactory;

  public FinanceTerminationReadinessRpcServiceImpl(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public TerminationReadinessReply checkReadiness(long tenantId) {
    if (tenantId <= 0) {
      return TerminationReadinessReply.failure("alop-finance", tenantId, "INVALID_TENANT_ID", "tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FinanceMapper mapper = session.getMapper(FinanceMapper.class);
      List<String> blockers = new ArrayList<>();
      if (mapper.countOpenReceivables(tenantId) > 0) blockers.add("open_receivables");
      if (mapper.countUnidentifiedCollections(tenantId) > 0) blockers.add("unidentified_collections");
      if (mapper.countHeldSecurityDeposits(tenantId) > 0) blockers.add("held_security_deposits");
      if (mapper.countReservedRefunds(tenantId) > 0) blockers.add("reserved_refunds");
      if (mapper.countOpenReconciliationExceptions(tenantId) > 0) blockers.add("open_reconciliation_exceptions");
      return TerminationReadinessReply.blocked("alop-finance", tenantId, blockers);
    } catch (RuntimeException ex) {
      return TerminationReadinessReply.failure(
          "alop-finance", tenantId, "READINESS_CHECK_UNAVAILABLE", "Finance readiness probe unavailable");
    }
  }
}
