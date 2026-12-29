package cc.ivera.alop.ap.infrastructure.config;

import cc.ivera.alop.ap.application.service.ApPayableService;
import cc.ivera.alop.ap.application.service.PaymentWithdrawBridgePort;
import cc.ivera.alop.ap.infrastructure.integration.HttpPaymentWithdrawBridgeAdapter;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.ap.infrastructure.persistence.mapper")
public class ApServiceConfiguration {

  @Bean
  JdbcOutboxStore apOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  ApPayableService apPayableService(
      SqlSessionFactory sqlSessionFactory,
      @Value("${alop.ap.worker-id:15}") long workerId,
      JdbcOutboxStore apOutboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    ApPayableService service = new ApPayableService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), new JdbcAuditLogWriter(ids::nextId));
    service.setOutboxSupport(apOutboxStore, internalContextProvider.getIfAvailable());
    return service;
  }

  @Bean
  @ConditionalOnMissingBean(PaymentWithdrawBridgePort.class)
  PaymentWithdrawBridgePort paymentWithdrawBridgePort(
      @Value("${alop.payment.internal-base-url:}") String paymentBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    return new HttpPaymentWithdrawBridgeAdapter(paymentBaseUrl, internalAuthToken);
  }
}
