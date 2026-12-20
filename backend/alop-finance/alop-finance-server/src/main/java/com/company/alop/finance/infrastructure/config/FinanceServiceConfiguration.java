package com.company.alop.finance.infrastructure.config;

import com.company.alop.finance.application.service.EscrowBankInstructionService;
import com.company.alop.finance.application.service.FinanceAllocationService;
import com.company.alop.finance.application.service.FinanceEnterpriseService;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class FinanceServiceConfiguration {

  @Bean
  SnowflakeIdGenerator financeIdGenerator(@Value("${alop.finance.worker-id:12}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcOutboxStore financeOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  JdbcAuditLogWriter financeAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  FinanceAllocationService financeAllocationService(
      DataSource dataSource,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider,
      JdbcAuditLogWriter financeAuditLogWriter) {
    return new FinanceAllocationService(
        dataSource, ids::nextId, Clock.systemUTC(), outboxStore, contextProvider.getIfAvailable(),
        financeAuditLogWriter);
  }

  @Bean
  FinanceEnterpriseService financeEnterpriseService(
      DataSource dataSource,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider,
      JdbcAuditLogWriter financeAuditLogWriter) {
    return new FinanceEnterpriseService(
        dataSource, ids::nextId, Clock.systemUTC(), outboxStore, contextProvider.getIfAvailable(),
        financeAuditLogWriter);
  }

  @Bean
  EscrowBankInstructionService escrowBankInstructionService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new EscrowBankInstructionService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
