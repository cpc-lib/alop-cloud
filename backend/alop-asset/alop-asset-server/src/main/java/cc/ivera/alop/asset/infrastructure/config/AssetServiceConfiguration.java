package cc.ivera.alop.asset.infrastructure.config;

import cc.ivera.alop.asset.application.service.AssetGovernanceService;
import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.asset.application.service.AssetMediaService;
import cc.ivera.alop.asset.application.service.UtilityParkingService;
import cc.ivera.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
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
  AssetMediaService assetMediaService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider) {
    return new AssetMediaService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), outboxStore, contextProvider.getIfAvailable());
  }
}
