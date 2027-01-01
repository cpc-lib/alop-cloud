package cc.ivera.alop.agreement.interfaces.rpc;

import cc.ivera.alop.agreement.infrastructure.persistence.mapper.AgreementMapper;
import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

@DubboService(version = "1.0.0", group = TenantTerminationReadinessRpcService.GROUP_AGREEMENT)
public class AgreementTerminationReadinessRpcServiceImpl implements TenantTerminationReadinessRpcService {

  private final SqlSessionFactory sqlSessionFactory;

  public AgreementTerminationReadinessRpcServiceImpl(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public TerminationReadinessReply checkReadiness(long tenantId) {
    if (tenantId <= 0) {
      return TerminationReadinessReply.failure("alop-agreement", tenantId, "INVALID_TENANT_ID", "tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AgreementMapper mapper = session.getMapper(AgreementMapper.class);
      List<String> blockers = new ArrayList<>();
      if (mapper.countActiveAgreements(tenantId) > 0) blockers.add("active_agreements");
      if (mapper.countOpenAgreementChanges(tenantId) > 0) blockers.add("open_agreement_changes");
      if (mapper.countOpenHandovers(tenantId) > 0) blockers.add("open_handovers");
      if (mapper.countOpenSaleSubscriptions(tenantId) > 0) blockers.add("open_sale_subscriptions");
      if (mapper.countOpenSaleContracts(tenantId) > 0) blockers.add("open_sale_contracts");
      if (mapper.countUnknownSaleFilings(tenantId) > 0) blockers.add("unknown_sale_filings");
      if (mapper.countOpenSaleCancellations(tenantId) > 0) blockers.add("open_sale_cancellations");
      return TerminationReadinessReply.blocked("alop-agreement", tenantId, blockers);
    } catch (RuntimeException ex) {
      return TerminationReadinessReply.failure(
          "alop-agreement", tenantId, "READINESS_CHECK_UNAVAILABLE", "Agreement readiness probe unavailable");
    }
  }
}
