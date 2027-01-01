package cc.ivera.alop.invoice.interfaces.rpc;

import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import cc.ivera.alop.invoice.infrastructure.persistence.mapper.InvoiceMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

@DubboService(version = "1.0.0", group = TenantTerminationReadinessRpcService.GROUP_INVOICE)
public class InvoiceTerminationReadinessRpcServiceImpl implements TenantTerminationReadinessRpcService {

  private final SqlSessionFactory sqlSessionFactory;

  public InvoiceTerminationReadinessRpcServiceImpl(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public TerminationReadinessReply checkReadiness(long tenantId) {
    if (tenantId <= 0) {
      return TerminationReadinessReply.failure("alop-invoice", tenantId, "INVALID_TENANT_ID", "tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      List<String> blockers = new ArrayList<>();
      if (mapper.countOpenInvoiceApplications(tenantId) > 0) {
        blockers.add("open_invoice_applications");
      }
      if (mapper.countOpenRedFlushApplications(tenantId) > 0) {
        blockers.add("open_red_flush_applications");
      }
      return TerminationReadinessReply.blocked("alop-invoice", tenantId, blockers);
    } catch (RuntimeException ex) {
      return TerminationReadinessReply.failure(
          "alop-invoice", tenantId, "READINESS_CHECK_UNAVAILABLE", "Invoice readiness probe unavailable");
    }
  }
}
