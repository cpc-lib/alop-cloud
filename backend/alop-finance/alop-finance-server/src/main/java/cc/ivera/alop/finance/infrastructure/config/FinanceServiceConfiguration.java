package cc.ivera.alop.finance.infrastructure.config;

import cc.ivera.alop.finance.application.command.FinanceCommandHandler;
import cc.ivera.alop.finance.application.query.FinanceQueryHandler;
import cc.ivera.alop.finance.application.service.EscrowBankInstructionService;
import cc.ivera.alop.finance.application.service.FinanceAllocationService;
import cc.ivera.alop.finance.application.service.FinanceEnterpriseService;
import cc.ivera.alop.finance.application.service.FinancePaymentWithdrawPort;
import cc.ivera.alop.finance.application.service.ReconciliationCenterService;
import cc.ivera.alop.finance.domain.service.FinanceDomainService;
import cc.ivera.alop.finance.infrastructure.integration.FinanceClientAdapter;
import cc.ivera.alop.finance.infrastructure.integration.HttpFinancePaymentWithdrawAdapter;
import cc.ivera.alop.finance.infrastructure.integration.OutboxFinanceEventPublisher;
import cc.ivera.alop.finance.infrastructure.persistence.repository.MybatisFinanceRepository;
import cc.ivera.alop.finance.infrastructure.reconciliation.AlipayOfficialStatementAdapter;
import cc.ivera.alop.finance.infrastructure.reconciliation.RustfsRawStatementArchiveAdapter;
import cc.ivera.alop.finance.infrastructure.reconciliation.WechatOfficialStatementAdapter;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import java.util.List;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.common.workflow.HttpWorkflowApprovalAdapter;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.finance.infrastructure.persistence.mapper")
public class FinanceServiceConfiguration {

  @Bean
  SnowflakeIdGenerator financeIdGenerator(@Value("${alop.finance.worker-id:12}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcOutboxStore financeOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  JdbcAuditLogWriter financeAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  FinanceAllocationService financeAllocationService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider,
      JdbcAuditLogWriter financeAuditLogWriter) {
    return new FinanceAllocationService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), outboxStore,
        contextProvider.getIfAvailable(), financeAuditLogWriter);
  }

  @Bean
  FinanceEnterpriseService financeEnterpriseService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider,
      JdbcAuditLogWriter financeAuditLogWriter,
      ObjectProvider<FinancePaymentWithdrawPort> rpcPaymentWithdrawPortProvider,
      ObjectProvider<WorkflowApprovalPort> rpcWorkflowApprovalPortProvider,
      @Value("${alop.payment.internal-base-url:}") String paymentBaseUrl,
      @Value("${alop.finance.settlement-approval-gate.enabled:false}") boolean settlementApprovalGateEnabled,
      @Value("${alop.workflow.internal-base-url:http://alop-workflow:48104}") String workflowBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    FinanceEnterpriseService service = new FinanceEnterpriseService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), outboxStore,
        contextProvider.getIfAvailable(), financeAuditLogWriter);
    FinancePaymentWithdrawPort rpcPort = rpcPaymentWithdrawPortProvider.getIfAvailable();
    service.setPaymentWithdrawPort(
        rpcPort != null ? rpcPort : new HttpFinancePaymentWithdrawAdapter(paymentBaseUrl, internalAuthToken));
    if (settlementApprovalGateEnabled) {
      WorkflowApprovalPort wfPort = rpcWorkflowApprovalPortProvider.getIfAvailable();
      service.setWorkflowApprovalPort(
          wfPort != null ? wfPort : new HttpWorkflowApprovalAdapter(workflowBaseUrl, internalAuthToken));
    }
    return service;
  }

  @Bean
  EscrowBankInstructionService escrowBankInstructionService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new EscrowBankInstructionService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  ReconciliationCenterService reconciliationCenterService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      @Value("${alop.finance.reconciliation.rustfs-endpoint:}") String rustfsEndpoint,
      @Value("${alop.finance.reconciliation.rustfs-bucket:alop-reconciliation}") String rustfsBucket) {
    return new ReconciliationCenterService(
        sqlSessionFactory,
        ids::nextId,
        Clock.systemUTC(),
        List.of(
            WechatOfficialStatementAdapter.failClosedUnconfigured(),
            AlipayOfficialStatementAdapter.failClosedUnconfigured()),
        new RustfsRawStatementArchiveAdapter(rustfsEndpoint, rustfsBucket));
  }

  @Bean
  MybatisFinanceRepository financeDomainRepository(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new MybatisFinanceRepository(sqlSessionFactory, ids::nextId);
  }

  @Bean
  FinanceDomainService financeDomainService() {
    return new FinanceDomainService();
  }

  @Bean
  OutboxFinanceEventPublisher financeDomainEventPublisher(
      DataSource dataSource,
      JdbcOutboxStore financeOutboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider,
      SnowflakeIdGenerator ids) {
    return new OutboxFinanceEventPublisher(
        dataSource, financeOutboxStore, contextProvider.getIfAvailable(), ids::nextId);
  }

  @Bean
  FinanceCommandHandler financeCommandHandler(
      FinanceDomainService financeDomainService,
      MybatisFinanceRepository repository,
      OutboxFinanceEventPublisher publisher,
      SnowflakeIdGenerator ids) {
    return new FinanceCommandHandler(
        financeDomainService, repository, repository, repository, repository, repository, repository,
        publisher, ids::nextId, Clock.systemUTC());
  }

  @Bean
  FinanceQueryHandler financeQueryHandler(MybatisFinanceRepository repository) {
    return new FinanceQueryHandler(repository, repository, repository);
  }

  @Bean
  FinanceClientAdapter financeClientAdapter(FinanceQueryHandler financeQueryHandler) {
    return new FinanceClientAdapter(financeQueryHandler);
  }
}
