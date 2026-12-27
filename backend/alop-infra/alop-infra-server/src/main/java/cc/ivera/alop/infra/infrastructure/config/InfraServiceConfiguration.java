package cc.ivera.alop.infra.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.infra.application.service.GeoCodingService;
import cc.ivera.alop.infra.application.service.SystemInfraService;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCredentialResolver;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoMode;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.ResolvedCredential;
import cc.ivera.alop.infra.domain.repository.IntegrationTaskRepository;
import cc.ivera.alop.infra.infrastructure.geo.AmapWebServiceGeoAdapter;
import cc.ivera.alop.infra.infrastructure.persistence.repository.MyBatisIntegrationTaskRepository;
import java.time.Clock;
import java.util.Optional;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.infra.infrastructure.persistence.mapper")
public class InfraServiceConfiguration {

  @Bean
  SnowflakeIdGenerator infraIdGenerator(@Value("${alop.infra.worker-id:24}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  SystemInfraService systemInfraService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      @Value("${spring.application.name:alop-infra}") String serviceName,
      @Value("${spring.profiles.active:default}") String activeProfile) {
    return new SystemInfraService(sqlSessionFactory, ids::nextId, Clock.systemUTC(), serviceName, activeProfile);
  }

  @Bean
  IntegrationTaskRepository integrationTaskRepository(SqlSessionFactory sqlSessionFactory) {
    return new MyBatisIntegrationTaskRepository(sqlSessionFactory);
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
