package com.company.alop.search.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.search.application.service.TenantSearchIndexService;
import com.company.alop.search.infrastructure.persistence.repository.JdbcSearchDocumentRepository;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class SearchServiceConfiguration {

  @Bean
  SnowflakeIdGenerator searchIdGenerator(@Value("${alop.search.worker-id:36}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcSearchDocumentRepository jdbcSearchDocumentRepository(
      DataSource dataSource, SnowflakeIdGenerator ids) {
    return new JdbcSearchDocumentRepository(dataSource, ids::nextId, Clock.systemUTC());
  }

  @Bean
  TenantSearchIndexService tenantSearchIndexService(JdbcSearchDocumentRepository repository) {
    return new TenantSearchIndexService(repository);
  }
}
