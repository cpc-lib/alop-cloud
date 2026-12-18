package com.company.alop.asset.infrastructure.config;

import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.asset.application.service.UtilityParkingService;
import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AssetServiceConfiguration {

  @Bean
  JdbcAssetRepository jdbcAssetRepository(DataSource dataSource) {
    return new JdbcAssetRepository(dataSource);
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
