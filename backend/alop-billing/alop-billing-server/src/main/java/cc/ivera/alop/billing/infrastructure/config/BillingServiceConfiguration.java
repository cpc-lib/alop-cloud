package cc.ivera.alop.billing.infrastructure.config;

import cc.ivera.alop.billing.application.service.BillingService;
import cc.ivera.alop.billing.application.service.RentAndUtilityRuleService;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.billing.infrastructure.persistence.mapper")
public class BillingServiceConfiguration {

  @Bean
  JdbcOutboxStore billingOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  SnowflakeIdGenerator billingIdGenerator(@Value("${alop.billing.worker-id:18}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  BillingService billingService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider) {
    return new BillingService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), outboxStore, internalContextProvider.getIfAvailable());
  }

  @Bean
  RentAndUtilityRuleService rentAndUtilityRuleService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids) {
    return new RentAndUtilityRuleService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }
}
