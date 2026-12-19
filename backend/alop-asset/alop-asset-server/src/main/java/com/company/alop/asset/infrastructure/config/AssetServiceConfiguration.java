package com.company.alop.asset.infrastructure.config;

import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.asset.application.service.UtilityParkingService;
import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AssetServiceConfiguration {

  @Bean
  JdbcAssetRepository jdbcAssetRepository(
      DataSource dataSource, ObjectProvider<DataScopeTargetResolver> targetResolverProvider) {
    return new JdbcAssetRepository(dataSource, targetResolverProvider.getIfAvailable());
  }

  @Bean
  AssetHierarchyService assetHierarchyService(JdbcAssetRepository repository) {
    return new AssetHierarchyService(repository);
  }

  @Bean
  UtilityParkingService utilityParkingService(DataSource dataSource) {
    return new UtilityParkingService(dataSource);
  }
}
