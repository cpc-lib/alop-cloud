package cc.ivera.alop.integration.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.integration.application.service.IntegrationTaskService;
import cc.ivera.alop.integration.domain.repository.ExternalProviderRepository;
import cc.ivera.alop.integration.infrastructure.integration.ProviderHealthProbeAdapter;
import cc.ivera.alop.integration.infrastructure.persistence.repository.MyBatisExternalProviderRepository;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.integration.infrastructure.persistence.mapper")
public class IntegrationServiceConfiguration {

  @Bean
  SnowflakeIdGenerator integrationIdGenerator(
      @Value("${alop.integration.worker-id:25}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  IntegrationTaskService integrationTaskService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new IntegrationTaskService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  ExternalProviderRepository externalProviderRepository(SqlSessionFactory sqlSessionFactory) {
    return new MyBatisExternalProviderRepository(sqlSessionFactory);
  }

  @Bean
  ProviderHealthProbeAdapter providerHealthProbeAdapter() {
    return new ProviderHealthProbeAdapter(Clock.systemUTC());
  }
}
