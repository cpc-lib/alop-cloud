package com.company.alop.operations.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.operations.application.command.OperationsCommandHandler;
import com.company.alop.operations.application.query.OperationsQueryHandler;
import com.company.alop.operations.application.service.OperationsWorkOrderService;
import com.company.alop.operations.application.service.WorkOrderBillingDispatchService;
import com.company.alop.operations.domain.service.OperationsDomainService;
import com.company.alop.operations.infrastructure.integration.OperationsClientAdapter;
import com.company.alop.operations.infrastructure.integration.OutboxOperationsEventPublisher;
import com.company.alop.operations.infrastructure.persistence.repository.MybatisOperationsRepository;
import java.time.Clock;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.operations.infrastructure.persistence.mapper")
public class OperationsServiceConfiguration {

  @Bean
  OperationsWorkOrderService operationsWorkOrderService(
      SqlSessionFactory sqlSessionFactory, @Value("${alop.operations.worker-id:29}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new OperationsWorkOrderService(sqlSessionFactory, ids::nextId);
  }

  @Bean
  WorkOrderBillingDispatchService workOrderBillingDispatchService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator operationsIdGenerator,
      JdbcOutboxStore operationsOutboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider) {
    return new WorkOrderBillingDispatchService(
        sqlSessionFactory,
        operationsIdGenerator::nextId,
        Clock.systemUTC(),
        operationsOutboxStore,
        contextProvider.getIfAvailable());
  }

  @Bean
  SnowflakeIdGenerator operationsIdGenerator(
      @Value("${alop.operations.worker-id:29}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcOutboxStore operationsOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  MybatisOperationsRepository operationsRepository(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator operationsIdGenerator) {
    return new MybatisOperationsRepository(sqlSessionFactory, operationsIdGenerator::nextId);
  }

  @Bean
  OperationsDomainService operationsDomainService() {
    return new OperationsDomainService();
  }

  @Bean
  OutboxOperationsEventPublisher operationsEventPublisher(
      DataSource dataSource,
      JdbcOutboxStore operationsOutboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider,
      SnowflakeIdGenerator operationsIdGenerator) {
    return new OutboxOperationsEventPublisher(
        dataSource, operationsOutboxStore, contextProvider.getIfAvailable(),
        operationsIdGenerator::nextId);
  }

  @Bean
  OperationsCommandHandler operationsCommandHandler(
      OperationsDomainService operationsDomainService,
      MybatisOperationsRepository operationsRepository,
      OutboxOperationsEventPublisher operationsEventPublisher,
      SnowflakeIdGenerator operationsIdGenerator) {
    return new OperationsCommandHandler(
        operationsDomainService, operationsRepository, operationsRepository,
        operationsRepository, operationsRepository, operationsRepository, operationsRepository,
        operationsEventPublisher, operationsIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  OperationsQueryHandler operationsQueryHandler(
      MybatisOperationsRepository operationsRepository) {
    return new OperationsQueryHandler(
        operationsRepository, operationsRepository, operationsRepository,
        operationsRepository, operationsRepository, operationsRepository, Clock.systemUTC());
  }

  @Bean
  OperationsClientAdapter operationsClientAdapter(OperationsQueryHandler operationsQueryHandler) {
    return new OperationsClientAdapter(operationsQueryHandler);
  }
}
