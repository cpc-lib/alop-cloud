package com.company.alop.ap.infrastructure.config;

import com.company.alop.ap.application.service.ApPayableService;
import com.company.alop.ap.application.service.PaymentWithdrawBridgePort;
import com.company.alop.ap.infrastructure.integration.HttpPaymentWithdrawBridgeAdapter;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.ap.infrastructure.persistence.mapper")
public class ApServiceConfiguration {

  @Bean
  ApPayableService apPayableService(
      SqlSessionFactory sqlSessionFactory, @Value("${alop.ap.worker-id:15}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new ApPayableService(sqlSessionFactory, ids::nextId, Clock.systemUTC(), new JdbcAuditLogWriter(ids::nextId));
  }

  @Bean
  PaymentWithdrawBridgePort paymentWithdrawBridgePort(
      @Value("${alop.payment.internal-base-url:}") String paymentBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    return new HttpPaymentWithdrawBridgeAdapter(paymentBaseUrl, internalAuthToken);
  }
}
