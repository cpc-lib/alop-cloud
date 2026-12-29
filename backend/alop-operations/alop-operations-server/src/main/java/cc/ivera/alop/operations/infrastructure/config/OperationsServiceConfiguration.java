package cc.ivera.alop.operations.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.common.workflow.HttpWorkflowApprovalAdapter;
import cc.ivera.alop.framework.common.workflow.WorkflowApprovalPort;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.operations.application.command.OperationsCommandHandler;
import cc.ivera.alop.operations.application.query.OperationsQueryHandler;
import cc.ivera.alop.operations.application.service.HrLeaveRequestService;
import cc.ivera.alop.operations.application.service.OperationsWorkOrderService;
import cc.ivera.alop.operations.application.service.WorkOrderBillingDispatchService;
import cc.ivera.alop.operations.domain.service.OperationsDomainService;
import cc.ivera.alop.operations.infrastructure.integration.OperationsClientAdapter;
import cc.ivera.alop.operations.infrastructure.integration.OutboxOperationsEventPublisher;
import cc.ivera.alop.operations.infrastructure.persistence.repository.MybatisOperationsRepository;
import java.time.Clock;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.operations.infrastructure.persistence.mapper")
public class OperationsServiceConfiguration {

  @Bean
  OperationsWorkOrderService operationsWorkOrderService(
      SqlSessionFactory sqlSessionFactory, @Value("${alop.operations.worker-id:29}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new OperationsWorkOrderService(sqlSessionFactory, ids::nextId);
  }

  @Bean
  HrLeaveRequestService hrLeaveRequestService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator operationsIdGenerator,
      ObjectProvider<WorkflowApprovalPort> rpcWorkflowApprovalPortProvider,
      @Value("${alop.operations.hr-leave-approval-gate.enabled:false}") boolean hrLeaveApprovalGateEnabled,
      @Value("${alop.workflow.internal-base-url:http://alop-workflow:48104}") String workflowBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    HrLeaveRequestService svc = new HrLeaveRequestService(
        sqlSessionFactory, operationsIdGenerator::nextId, Clock.systemUTC());
    if (hrLeaveApprovalGateEnabled) {
      WorkflowApprovalPort rpcPort = rpcWorkflowApprovalPortProvider.getIfAvailable();
      svc.setWorkflowApprovalPort(
          rpcPort != null ? rpcPort : new HttpWorkflowApprovalAdapter(workflowBaseUrl, internalAuthToken));
    }
    return svc;
  }

  @Bean
  WorkOrderBillingDispatchService workOrderBillingDispatchService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator operationsIdGenerator,
      JdbcOutboxStore operationsOutboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider,
      ObjectProvider<WorkflowApprovalPort> rpcWorkflowApprovalPortProvider,
      @Value("${alop.operations.quote-approval-gate.enabled:false}") boolean quoteApprovalGateEnabled,
      @Value("${alop.workflow.internal-base-url:http://alop-workflow:48104}") String workflowBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    WorkOrderBillingDispatchService svc = new WorkOrderBillingDispatchService(
        sqlSessionFactory,
        operationsIdGenerator::nextId,
        Clock.systemUTC(),
        operationsOutboxStore,
        contextProvider.getIfAvailable());
    if (quoteApprovalGateEnabled) {
      WorkflowApprovalPort rpcPort = rpcWorkflowApprovalPortProvider.getIfAvailable();
      svc.setWorkflowApprovalPort(
          rpcPort != null ? rpcPort : new HttpWorkflowApprovalAdapter(workflowBaseUrl, internalAuthToken));
    }
    return svc;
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
