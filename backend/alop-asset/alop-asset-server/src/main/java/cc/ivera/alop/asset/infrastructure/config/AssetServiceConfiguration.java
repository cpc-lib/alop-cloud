package cc.ivera.alop.asset.infrastructure.config;

import cc.ivera.alop.asset.application.service.AssetGovernanceService;
import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.asset.application.service.GeoCodingService;
import cc.ivera.alop.asset.application.service.UtilityParkingService;
import cc.ivera.alop.asset.domain.geo.GeoCodingModels.GeoCredentialResolver;
import cc.ivera.alop.asset.domain.geo.GeoCodingModels.GeoMode;
import cc.ivera.alop.asset.domain.geo.GeoCodingModels.ResolvedCredential;
import cc.ivera.alop.asset.infrastructure.geo.AmapWebServiceGeoAdapter;
import cc.ivera.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import java.util.Optional;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.datascope.DataScopeTargetResolver;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.asset.infrastructure.persistence.mapper")
public class AssetServiceConfiguration {

  @Bean
  SnowflakeIdGenerator assetIdGenerator(@Value("${alop.asset.worker-id:16}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcOutboxStore assetOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  JdbcAssetRepository jdbcAssetRepository(
      SqlSessionFactory sqlSessionFactory, ObjectProvider<DataScopeTargetResolver> targetResolverProvider) {
    return new JdbcAssetRepository(sqlSessionFactory, targetResolverProvider.getIfAvailable());
  }

  @Bean
  AssetHierarchyService assetHierarchyService(
      JdbcAssetRepository repository,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider) {
    return new AssetHierarchyService(
        repository, ids::nextId, Clock.systemUTC(), outboxStore, contextProvider.getIfAvailable());
  }

  @Bean
  UtilityParkingService utilityParkingService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new UtilityParkingService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  AssetGovernanceService assetGovernanceService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new AssetGovernanceService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  AmapWebServiceGeoAdapter amapWebServiceGeoAdapter(
      @Value("${alop.geo.amap.base-url:https://restapi.amap.com}") String baseUrl) {
    return new AmapWebServiceGeoAdapter(baseUrl);
  }

  @Bean
  GeoCodingService geoCodingService(
      AmapWebServiceGeoAdapter adapter,
      @Value("${alop.geo.amap.web-service-key:}") String platformKey,
      @Value("${alop.geo.amap.monthly-quota:5000}") int monthlyQuota) {
    GeoCredentialResolver resolver = tenantId -> {
      if (platformKey == null || platformKey.isBlank()) {
        return Optional.empty();
      }
      return Optional.of(new ResolvedCredential(GeoMode.PLATFORM_MANAGED, platformKey.trim(), monthlyQuota));
    };
    return new GeoCodingService(adapter, resolver, Clock.systemUTC());
  }
}
