package cc.ivera.alop.agreement.infrastructure.config;

import cc.ivera.alop.agreement.api.client.AgreementClient;
import cc.ivera.alop.agreement.application.handler.AgreementCommandHandler;
import cc.ivera.alop.agreement.application.handler.AgreementEventPublisher;
import cc.ivera.alop.agreement.application.handler.AgreementTransactionPort;
import cc.ivera.alop.agreement.application.handler.HandoverCommandHandler;
import cc.ivera.alop.agreement.application.handler.ResourceTransferCommandHandler;
import cc.ivera.alop.agreement.application.query.AgreementQueryHandler;
import cc.ivera.alop.agreement.application.saga.AgreementSignSagaCoordinator;
import cc.ivera.alop.agreement.application.saga.ReservationCommitPort;
import cc.ivera.alop.agreement.application.saga.ResourceTransferSagaCoordinator;
import cc.ivera.alop.agreement.application.sale.SalePresaleService;
import cc.ivera.alop.agreement.application.service.AgreementExtensionsService;
import cc.ivera.alop.agreement.application.service.AgreementLifecycleService;
import cc.ivera.alop.agreement.application.service.AgreementRenewalAndHandoverService;
import cc.ivera.alop.agreement.application.service.FinanceCloseReadinessPort;
import cc.ivera.alop.agreement.infrastructure.client.HttpFinanceCloseReadinessAdapter;
import cc.ivera.alop.agreement.domain.repository.AgreementChangeRepository;
import cc.ivera.alop.agreement.domain.repository.AgreementItemRepository;
import cc.ivera.alop.agreement.domain.repository.AgreementPartyRepository;
import cc.ivera.alop.agreement.domain.repository.AgreementRepository;
import cc.ivera.alop.agreement.domain.repository.AgreementSignSagaRepository;
import cc.ivera.alop.agreement.domain.repository.AgreementSnapshotRepository;
import cc.ivera.alop.agreement.domain.repository.HandoverRepository;
import cc.ivera.alop.agreement.domain.repository.RenewalPriorityRepository;
import cc.ivera.alop.agreement.domain.repository.ResourceTransferRepository;
import cc.ivera.alop.agreement.domain.repository.ResourceTransferSagaRepository;
import cc.ivera.alop.agreement.domain.repository.SignatureProcessRepository;
import cc.ivera.alop.agreement.infrastructure.client.HttpReservationAssetClient;
import cc.ivera.alop.agreement.infrastructure.integration.AgreementClientAdapter;
import cc.ivera.alop.agreement.infrastructure.integration.OutboxAgreementEventPublisher;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisAgreementChangeRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisAgreementItemRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisAgreementPartyRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisAgreementRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSignSagaRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSnapshotRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisAgreementTransactionPort;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisHandoverRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisRenewalPriorityRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisResourceTransferRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisResourceTransferSagaRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisSignatureProcessRepository;
import cc.ivera.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSessionSupport;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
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
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.agreement.infrastructure.persistence.mapper")
public class AgreementServiceConfiguration {

  @Bean
  JdbcOutboxStore agreementOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  SnowflakeIdGenerator agreementIdGenerator(@Value("${alop.agreement.worker-id:14}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcAuditLogWriter agreementAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  AgreementLifecycleService agreementLifecycleService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider,
      JdbcAuditLogWriter agreementAuditLogWriter,
      ObjectProvider<FinanceCloseReadinessPort> rpcCloseReadinessPortProvider,
      ObjectProvider<WorkflowApprovalPort> rpcWorkflowApprovalPortProvider,
      @Value("${alop.agreement.finance-close-gate.enabled:false}") boolean financeGateEnabled,
      @Value("${alop.finance.internal-base-url:}") String financeBaseUrl,
      @Value("${alop.agreement.approval-gate.enabled:false}") boolean approvalGateEnabled,
      @Value("${alop.workflow.internal-base-url:http://alop-workflow:48104}") String workflowBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    AgreementLifecycleService svc = new AgreementLifecycleService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), outboxStore,
        internalContextProvider.getIfAvailable(), agreementAuditLogWriter);
    if (financeGateEnabled) {
      FinanceCloseReadinessPort rpcPort = rpcCloseReadinessPortProvider.getIfAvailable();
      svc.setFinanceCloseReadinessPort(
          rpcPort != null ? rpcPort : new HttpFinanceCloseReadinessAdapter(financeBaseUrl, internalAuthToken));
    }
    if (approvalGateEnabled) {
      WorkflowApprovalPort wfPort = rpcWorkflowApprovalPortProvider.getIfAvailable();
      svc.setWorkflowApprovalPort(
          wfPort != null ? wfPort : new HttpWorkflowApprovalAdapter(workflowBaseUrl, internalAuthToken));
    }
    return svc;
  }

  @Bean
  AgreementExtensionsService agreementExtensionsService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new AgreementExtensionsService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  AgreementRenewalAndHandoverService agreementRenewalAndHandoverService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider,
      JdbcAuditLogWriter agreementAuditLogWriter) {
    return new AgreementRenewalAndHandoverService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), outboxStore,
        internalContextProvider.getIfAvailable(), agreementAuditLogWriter);
  }

  @Bean
  SalePresaleService salePresaleService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcAuditLogWriter agreementAuditLogWriter,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider) {
    return new SalePresaleService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), agreementAuditLogWriter,
        outboxStore, internalContextProvider.getIfAvailable());
  }

  @Bean
  MybatisAgreementSessionSupport agreementSessionSupport(DataSource dataSource) {
    return new MybatisAgreementSessionSupport(dataSource);
  }

  @Bean
  AgreementRepository agreementRepository(MybatisAgreementSessionSupport support) {
    return new MybatisAgreementRepository(support);
  }

  @Bean
  AgreementItemRepository agreementItemRepository(MybatisAgreementSessionSupport support) {
    return new MybatisAgreementItemRepository(support);
  }

  @Bean
  AgreementPartyRepository agreementPartyRepository(MybatisAgreementSessionSupport support) {
    return new MybatisAgreementPartyRepository(support);
  }

  @Bean
  AgreementChangeRepository agreementChangeRepository(MybatisAgreementSessionSupport support) {
    return new MybatisAgreementChangeRepository(support);
  }

  @Bean
  AgreementSnapshotRepository agreementSnapshotRepository(MybatisAgreementSessionSupport support) {
    return new MybatisAgreementSnapshotRepository(support);
  }

  @Bean
  SignatureProcessRepository signatureProcessRepository(MybatisAgreementSessionSupport support) {
    return new MybatisSignatureProcessRepository(support);
  }

  @Bean
  HandoverRepository handoverRepository(MybatisAgreementSessionSupport support) {
    return new MybatisHandoverRepository(support);
  }

  @Bean
  RenewalPriorityRepository renewalPriorityRepository(MybatisAgreementSessionSupport support) {
    return new MybatisRenewalPriorityRepository(support);
  }

  @Bean
  ResourceTransferRepository resourceTransferRepository(MybatisAgreementSessionSupport support) {
    return new MybatisResourceTransferRepository(support);
  }

  @Bean
  AgreementSignSagaRepository agreementSignSagaRepository(MybatisAgreementSessionSupport support) {
    return new MybatisAgreementSignSagaRepository(support);
  }

  @Bean
  ResourceTransferSagaRepository resourceTransferSagaRepository(MybatisAgreementSessionSupport support) {
    return new MybatisResourceTransferSagaRepository(support);
  }

  @Bean
  AgreementTransactionPort agreementTransactionPort(MybatisAgreementSessionSupport support) {
    return new MybatisAgreementTransactionPort(support);
  }

  @Bean
  AgreementEventPublisher agreementEventPublisher(
      DataSource dataSource,
      MybatisAgreementSessionSupport support,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new OutboxAgreementEventPublisher(
        dataSource, support, outboxStore, internalContextProvider.getIfAvailable(), ids::nextId);
  }

  @Bean
  AgreementCommandHandler agreementCommandHandler(
      AgreementRepository agreementRepository,
      AgreementItemRepository agreementItemRepository,
      AgreementPartyRepository agreementPartyRepository,
      AgreementChangeRepository agreementChangeRepository,
      SignatureProcessRepository signatureProcessRepository,
      RenewalPriorityRepository renewalPriorityRepository,
      AgreementEventPublisher eventPublisher,
      AgreementTransactionPort transactionPort,
      SnowflakeIdGenerator ids) {
    return new AgreementCommandHandler(
        agreementRepository, agreementItemRepository, agreementPartyRepository,
        agreementChangeRepository, signatureProcessRepository, renewalPriorityRepository,
        eventPublisher, transactionPort, ids::nextId);
  }

  @Bean
  HandoverCommandHandler handoverCommandHandler(
      AgreementRepository agreementRepository,
      HandoverRepository handoverRepository,
      AgreementTransactionPort transactionPort) {
    return new HandoverCommandHandler(agreementRepository, handoverRepository, transactionPort);
  }

  @Bean
  ResourceTransferCommandHandler resourceTransferCommandHandler(
      AgreementRepository agreementRepository,
      ResourceTransferRepository resourceTransferRepository,
      AgreementEventPublisher eventPublisher,
      AgreementTransactionPort transactionPort) {
    return new ResourceTransferCommandHandler(
        agreementRepository, resourceTransferRepository, eventPublisher, transactionPort);
  }

  @Bean
  AgreementQueryHandler agreementQueryHandler(
      AgreementRepository agreementRepository,
      AgreementPartyRepository partyRepository,
      ResourceTransferRepository transferRepository,
      HandoverRepository handoverRepository) {
    return new AgreementQueryHandler(
        agreementRepository, partyRepository, transferRepository, handoverRepository);
  }

  @Bean
  @ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "false", matchIfMissing = true)
  @ConditionalOnMissingBean(ReservationCommitPort.class)
  ReservationCommitPort reservationCommitPort(
      @Value("${alop.agreement.reservation.base-url:http://alop-reservation:48102}") String baseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    return new HttpReservationAssetClient(baseUrl, internalAuthToken);
  }

  @Bean
  AgreementClient agreementClient(
      AgreementQueryHandler queryHandler,
      AgreementRepository agreementRepository,
      HandoverRepository handoverRepository) {
    return new AgreementClientAdapter(queryHandler, agreementRepository, handoverRepository);
  }
}
