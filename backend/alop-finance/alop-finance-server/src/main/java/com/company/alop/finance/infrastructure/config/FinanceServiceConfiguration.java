package com.company.alop.finance.infrastructure.config;

import com.company.alop.finance.application.command.FinanceCommandHandler;
import com.company.alop.finance.application.query.FinanceQueryHandler;
import com.company.alop.finance.application.service.EscrowBankInstructionService;
import com.company.alop.finance.application.service.FinanceAllocationService;
import com.company.alop.finance.application.service.FinanceEnterpriseService;
import com.company.alop.finance.application.service.ReconciliationCenterService;
import com.company.alop.finance.domain.service.FinanceDomainService;
import com.company.alop.finance.infrastructure.integration.FinanceClientAdapter;
import com.company.alop.finance.infrastructure.integration.OutboxFinanceEventPublisher;
import com.company.alop.finance.infrastructure.persistence.repository.MybatisFinanceRepository;
import com.company.alop.finance.infrastructure.reconciliation.AlipayOfficialStatementAdapter;
import com.company.alop.finance.infrastructure.reconciliation.RustfsRawStatementArchiveAdapter;
import com.company.alop.finance.infrastructure.reconciliation.WechatOfficialStatementAdapter;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import java.util.List;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.finance.infrastructure.persistence.mapper")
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
      JdbcAuditLogWriter financeAuditLogWriter) {
    return new FinanceEnterpriseService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), outboxStore,
        contextProvider.getIfAvailable(), financeAuditLogWriter);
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
