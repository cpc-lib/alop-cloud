package com.company.alop.agreement.infrastructure.config;

import com.company.alop.agreement.api.client.AgreementClient;
import com.company.alop.agreement.application.handler.AgreementCommandHandler;
import com.company.alop.agreement.application.handler.AgreementEventPublisher;
import com.company.alop.agreement.application.handler.AgreementTransactionPort;
import com.company.alop.agreement.application.handler.HandoverCommandHandler;
import com.company.alop.agreement.application.handler.ResourceTransferCommandHandler;
import com.company.alop.agreement.application.query.AgreementQueryHandler;
import com.company.alop.agreement.application.saga.AgreementSignSagaCoordinator;
import com.company.alop.agreement.application.saga.ReservationCommitPort;
import com.company.alop.agreement.application.saga.ResourceTransferSagaCoordinator;
import com.company.alop.agreement.application.sale.SalePresaleService;
import com.company.alop.agreement.application.service.AgreementExtensionsService;
import com.company.alop.agreement.application.service.AgreementLifecycleService;
import com.company.alop.agreement.infrastructure.client.HttpFinanceCloseReadinessAdapter;
import com.company.alop.agreement.domain.repository.AgreementChangeRepository;
import com.company.alop.agreement.domain.repository.AgreementItemRepository;
import com.company.alop.agreement.domain.repository.AgreementPartyRepository;
import com.company.alop.agreement.domain.repository.AgreementRepository;
import com.company.alop.agreement.domain.repository.AgreementSignSagaRepository;
import com.company.alop.agreement.domain.repository.AgreementSnapshotRepository;
import com.company.alop.agreement.domain.repository.HandoverRepository;
import com.company.alop.agreement.domain.repository.RenewalPriorityRepository;
import com.company.alop.agreement.domain.repository.ResourceTransferRepository;
import com.company.alop.agreement.domain.repository.ResourceTransferSagaRepository;
import com.company.alop.agreement.domain.repository.SignatureProcessRepository;
import com.company.alop.agreement.infrastructure.client.HttpReservationAssetClient;
import com.company.alop.agreement.infrastructure.integration.AgreementClientAdapter;
import com.company.alop.agreement.infrastructure.integration.OutboxAgreementEventPublisher;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementChangeRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementItemRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementPartyRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSignSagaRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSnapshotRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementTransactionPort;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisHandoverRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisRenewalPriorityRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisResourceTransferRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisResourceTransferSagaRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisSignatureProcessRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSessionSupport;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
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
@MapperScan("com.company.alop.agreement.infrastructure.persistence.mapper")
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
      @Value("${alop.agreement.finance-close-gate.enabled:false}") boolean financeGateEnabled,
      @Value("${alop.finance.internal-base-url:}") String financeBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    AgreementLifecycleService svc = new AgreementLifecycleService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), outboxStore,
        internalContextProvider.getIfAvailable(), agreementAuditLogWriter);
    if (financeGateEnabled) {
      svc.setFinanceCloseReadinessPort(
          new HttpFinanceCloseReadinessAdapter(financeBaseUrl, internalAuthToken));
    }
    return svc;
  }

  @Bean
  AgreementExtensionsService agreementExtensionsService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new AgreementExtensionsService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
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
  ReservationCommitPort reservationCommitPort(
      @Value("${alop.agreement.reservation.base-url:http://alop-reservation:48102}") String baseUrl) {
    return new HttpReservationAssetClient(baseUrl);
  }

  @Bean
  AgreementSignSagaCoordinator agreementSignSagaCoordinator(
      AgreementSignSagaRepository repository,
      ReservationCommitPort reservationCommitPort,
      SnowflakeIdGenerator ids) {
    return new AgreementSignSagaCoordinator(repository, reservationCommitPort, ids::nextId);
  }

  @Bean
  ResourceTransferSagaCoordinator resourceTransferSagaCoordinator(
      ResourceTransferSagaRepository repository, SnowflakeIdGenerator ids) {
    return new ResourceTransferSagaCoordinator(repository, ids::nextId);
  }

  @Bean
  AgreementClient agreementClient(
      AgreementQueryHandler queryHandler,
      AgreementRepository agreementRepository,
      HandoverRepository handoverRepository) {
    return new AgreementClientAdapter(queryHandler, agreementRepository, handoverRepository);
  }
}
