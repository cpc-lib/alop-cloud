package cc.ivera.alop.infra.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.infra.application.service.GeoCodingService;
import cc.ivera.alop.infra.application.service.ServiceGovernanceService;
import cc.ivera.alop.infra.application.service.SystemInfraService;
import cc.ivera.alop.infra.domain.repository.AuditLogRepository;
import cc.ivera.alop.infra.domain.repository.IntegrationTaskRepository;
import cc.ivera.alop.infra.infrastructure.geo.AmapWebServiceGeoAdapter;
import cc.ivera.alop.infra.infrastructure.geo.RedisGeoCacheStore;
import cc.ivera.alop.infra.infrastructure.geo.RedisGeoQuotaStore;
import cc.ivera.alop.infra.infrastructure.geo.TenantAwareGeoCredentialResolver;
import cc.ivera.alop.infra.infrastructure.persistence.repository.MyBatisAuditLogRepository;
import cc.ivera.alop.infra.infrastructure.persistence.repository.MyBatisIntegrationTaskRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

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
  AuditLogRepository infraAuditLogRepository(SqlSessionFactory sqlSessionFactory) {
    return new MyBatisAuditLogRepository(sqlSessionFactory);
  }

  @Bean
  ServiceGovernanceService serviceGovernanceService(
      @Value("${spring.cloud.nacos.discovery.server-addr:nacos:8848}") String nacosServerAddr,
      @Value("${spring.cloud.nacos.discovery.namespace:alop}") String nacosNamespace,
      @Value("${spring.cloud.nacos.discovery.group:ALOP_GROUP}") String discoveryGroup,
      @Value("${alop.sentinel.group:ALOP_SENTINEL_GROUP}") String sentinelGroup,
      @Value("${alop.governance.gateway-actuator-url:http://alop-gateway:48090}") String gatewayActuatorUrl,
      AuditLogRepository infraAuditLogRepository,
      SnowflakeIdGenerator ids) {
    return new ServiceGovernanceService(
        nacosServerAddr, nacosNamespace, discoveryGroup, sentinelGroup,
        gatewayActuatorUrl, infraAuditLogRepository, ids::nextId, Clock.systemUTC());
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
  TenantAwareGeoCredentialResolver tenantAwareGeoCredentialResolver(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      @Value("${alop.geo.amap.web-service-key:}") String platformKey,
      @Value("${alop.geo.amap.monthly-quota:5000}") int monthlyQuota) {
    return new TenantAwareGeoCredentialResolver(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), platformKey, monthlyQuota);
  }

  @Bean
  GeoCodingService geoCodingService(
      AmapWebServiceGeoAdapter adapter,
      TenantAwareGeoCredentialResolver credentialResolver,
      ObjectProvider<StringRedisTemplate> redisTemplateProvider,
      ObjectProvider<ObjectMapper> objectMapperProvider) {
    Clock clock = Clock.systemUTC();
    StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
    if (redisTemplate != null) {
      ObjectMapper mapper = objectMapperProvider.getIfAvailable(ObjectMapper::new);
      return new GeoCodingService(
          adapter,
          credentialResolver,
          clock,
          Duration.ofDays(7),
          new RedisGeoCacheStore(redisTemplate, mapper, clock),
          new RedisGeoQuotaStore(redisTemplate));
    }
    return new GeoCodingService(adapter, credentialResolver, clock);
  }
}
