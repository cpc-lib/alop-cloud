package com.company.alop.asset.infrastructure.config;

import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.asset.application.service.UtilityParkingService;
import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AssetServiceConfiguration {

  @Bean
  SnowflakeIdGenerator assetIdGenerator(@Value("${alop.asset.worker-id:16}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcAssetRepository jdbcAssetRepository(
      DataSource dataSource, ObjectProvider<DataScopeTargetResolver> targetResolverProvider) {
    return new JdbcAssetRepository(dataSource, targetResolverProvider.getIfAvailable());
  }

  @Bean
  AssetHierarchyService assetHierarchyService(JdbcAssetRepository repository, SnowflakeIdGenerator ids) {
    return new AssetHierarchyService(repository, ids::nextId, Clock.systemUTC());
  }

  @Bean
  UtilityParkingService utilityParkingService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new UtilityParkingService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
