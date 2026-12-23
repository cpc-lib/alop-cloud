package com.company.alop.crm.infrastructure.config;

import com.company.alop.crm.application.command.CrmCommandHandler;
import com.company.alop.crm.application.query.CrmQueryHandler;
import com.company.alop.crm.application.service.CrmCustomerService;
import com.company.alop.crm.domain.service.CrmDomainService;
import com.company.alop.crm.infrastructure.integration.CrmClientAdapter;
import com.company.alop.crm.infrastructure.integration.OutboxCrmEventPublisher;
import com.company.alop.crm.infrastructure.persistence.repository.MybatisCrmRepository;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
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
@MapperScan("com.company.alop.crm.infrastructure.persistence.mapper")
public class CrmServiceConfiguration {

  @Bean
  SnowflakeIdGenerator crmIdGenerator(@Value("${alop.crm.worker-id:19}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  CrmCustomerService crmCustomerService(
      SqlSessionFactory sqlSessionFactory,
      ObjectProvider<DataScopeTargetResolver> targetResolverProvider,
      SnowflakeIdGenerator ids) {
    return new CrmCustomerService(sqlSessionFactory, ids::nextId, Clock.systemUTC(), targetResolverProvider.getIfAvailable());
  }

  @Bean
  JdbcOutboxStore crmOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  MybatisCrmRepository crmRepository(SqlSessionFactory sqlSessionFactory) {
    return new MybatisCrmRepository(sqlSessionFactory);
  }

  @Bean
  CrmDomainService crmDomainService() {
    return new CrmDomainService();
  }

  @Bean
  OutboxCrmEventPublisher crmEventPublisher(
      DataSource dataSource, JdbcOutboxStore crmOutboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider,
      SnowflakeIdGenerator crmIdGenerator) {
    return new OutboxCrmEventPublisher(
        dataSource, crmOutboxStore, contextProvider.getIfAvailable(), crmIdGenerator::nextId);
  }

  @Bean
  CrmCommandHandler crmCommandHandler(
      CrmDomainService crmDomainService, MybatisCrmRepository crmRepository,
      OutboxCrmEventPublisher crmEventPublisher, SnowflakeIdGenerator crmIdGenerator) {
    return new CrmCommandHandler(
        crmDomainService, crmRepository, crmRepository, crmRepository, crmRepository,
        crmRepository, crmRepository, crmRepository, crmEventPublisher,
        crmIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  CrmQueryHandler crmQueryHandler(MybatisCrmRepository crmRepository) {
    return new CrmQueryHandler(
        crmRepository, crmRepository, crmRepository, crmRepository, crmRepository);
  }

  @Bean
  CrmClientAdapter crmClientAdapter(CrmQueryHandler crmQueryHandler) {
    return new CrmClientAdapter(crmQueryHandler);
  }
}
