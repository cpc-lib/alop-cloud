package cc.ivera.alop.payment.interfaces.rpc;

import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import cc.ivera.alop.payment.infrastructure.persistence.mapper.PaymentMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

@DubboService(version = "1.0.0", group = TenantTerminationReadinessRpcService.GROUP_PAYMENT)
public class PaymentTerminationReadinessRpcServiceImpl implements TenantTerminationReadinessRpcService {

  private final SqlSessionFactory sqlSessionFactory;

  public PaymentTerminationReadinessRpcServiceImpl(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public TerminationReadinessReply checkReadiness(long tenantId) {
    if (tenantId <= 0) {
      return TerminationReadinessReply.failure("alop-payment", tenantId, "INVALID_TENANT_ID", "tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      PaymentMapper mapper = session.getMapper(PaymentMapper.class);
      List<String> blockers = new ArrayList<>();
      if (mapper.countInflightPayments(tenantId) > 0) {
        blockers.add("inflight_payments");
      }
      if (mapper.countInflightRefunds(tenantId) > 0) {
        blockers.add("inflight_refunds");
      }
      return TerminationReadinessReply.blocked("alop-payment", tenantId, blockers);
    } catch (RuntimeException ex) {
      return TerminationReadinessReply.failure(
          "alop-payment", tenantId, "READINESS_CHECK_UNAVAILABLE", "Payment readiness probe unavailable");
    }
  }
}
