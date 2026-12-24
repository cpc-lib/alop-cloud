package com.company.alop.payment.infrastructure.config;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.payment.application.service.PaymentLifecycleService;
import com.company.alop.payment.application.service.PaymentService;
import com.company.alop.payment.application.service.WithdrawOrderService;
import com.company.alop.payment.infrastructure.payout.AlipayUniTransferAdapter;
import com.company.alop.payment.infrastructure.payout.BankFallbackPayoutAdapter;
import com.company.alop.payment.infrastructure.payout.WechatV3TransferBillAdapter;
import java.time.Clock;
import java.util.List;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.payment.infrastructure.persistence.mapper")
public class PaymentServiceConfiguration {

  @Bean
  JdbcOutboxStore paymentOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  SnowflakeIdGenerator paymentIdGenerator(@Value("${alop.payment.worker-id:11}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  PaymentService paymentService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new PaymentService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  JdbcAuditLogWriter paymentAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  PaymentLifecycleService paymentLifecycleService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider,
      JdbcAuditLogWriter paymentAuditLogWriter) {
    return new PaymentLifecycleService(
        sqlSessionFactory,
        ids::nextId,
        Clock.systemUTC(),
        outboxStore,
        internalContextProvider.getIfAvailable(),
        paymentAuditLogWriter);
  }

  @Bean
  WithdrawOrderService withdrawOrderService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new WithdrawOrderService(
        sqlSessionFactory,
        ids::nextId,
        Clock.systemUTC(),
        List.of(
            WechatV3TransferBillAdapter.failClosed("WECHAT_REFUND"),
            WechatV3TransferBillAdapter.failClosed("WECHAT_TRANSFER"),
            AlipayUniTransferAdapter.failClosed("ALIPAY_REFUND"),
            AlipayUniTransferAdapter.failClosed("ALIPAY_TRANSFER"),
            new BankFallbackPayoutAdapter()));
  }
}
