package cc.ivera.alop.invoice.infrastructure.config;

import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.invoice.infrastructure.persistence.mapper")
public class InvoiceServiceConfiguration {

  @Bean
  SnowflakeIdGenerator invoiceIdGenerator(@Value("${alop.invoice.worker-id:26}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcAuditLogWriter invoiceAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  JdbcOutboxStore invoiceOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  InvoiceService invoiceService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcAuditLogWriter invoiceAuditLogWriter,
      JdbcOutboxStore invoiceOutboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider) {
    return new InvoiceService(
        sqlSessionFactory,
        ids::nextId,
        Clock.systemUTC(),
        invoiceAuditLogWriter,
        invoiceOutboxStore,
        contextProvider.getIfAvailable());
  }
}
