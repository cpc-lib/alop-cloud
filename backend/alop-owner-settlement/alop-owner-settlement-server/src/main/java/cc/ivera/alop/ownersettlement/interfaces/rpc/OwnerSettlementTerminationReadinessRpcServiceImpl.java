package cc.ivera.alop.ownersettlement.interfaces.rpc;

import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import cc.ivera.alop.ownersettlement.infrastructure.persistence.mapper.OwnerSettlementMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

@DubboService(version = "1.0.0", group = TenantTerminationReadinessRpcService.GROUP_OWNER_SETTLEMENT)
public class OwnerSettlementTerminationReadinessRpcServiceImpl implements TenantTerminationReadinessRpcService {

  private final SqlSessionFactory sqlSessionFactory;

  public OwnerSettlementTerminationReadinessRpcServiceImpl(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public TerminationReadinessReply checkReadiness(long tenantId) {
    if (tenantId <= 0) {
      return TerminationReadinessReply.failure("alop-owner-settlement", tenantId, "INVALID_TENANT_ID", "tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      OwnerSettlementMapper mapper = session.getMapper(OwnerSettlementMapper.class);
      List<String> blockers = new ArrayList<>();
      if (mapper.countActiveOwnerAgreements(tenantId) > 0) {
        blockers.add("active_owner_agreements");
      }
      if (mapper.countOpenSettlementBatches(tenantId) > 0) {
        blockers.add("open_settlement_batches");
      }
      return TerminationReadinessReply.blocked("alop-owner-settlement", tenantId, blockers);
    } catch (RuntimeException ex) {
      return TerminationReadinessReply.failure(
          "alop-owner-settlement", tenantId, "READINESS_CHECK_UNAVAILABLE", "Owner settlement readiness probe unavailable");
    }
  }
}
