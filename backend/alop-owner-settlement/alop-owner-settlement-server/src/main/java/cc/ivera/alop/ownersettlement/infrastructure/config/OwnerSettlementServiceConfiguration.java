package cc.ivera.alop.ownersettlement.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.ownersettlement.application.service.OwnerSettlementService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.ownersettlement.infrastructure.persistence.mapper")
public class OwnerSettlementServiceConfiguration {

  @Bean
  SnowflakeIdGenerator ownerSettlementIdGenerator(
      @Value("${alop.owner-settlement.worker-id:31}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcOutboxStore ownerSettlementOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  OwnerSettlementService ownerSettlementService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ownerSettlementIdGenerator,
      JdbcOutboxStore ownerSettlementOutboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider) {
    OwnerSettlementService service = new OwnerSettlementService(
        sqlSessionFactory, ownerSettlementIdGenerator::nextId, Clock.systemUTC());
    service.setOutboxSupport(ownerSettlementOutboxStore, internalContextProvider.getIfAvailable());
    return service;
  }
}
