package cc.ivera.alop.reservation.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.reservation.application.service.ReservationService;
import cc.ivera.alop.reservation.infrastructure.client.AssetVerificationClient;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.reservation.infrastructure.persistence.mapper")
public class ReservationServiceConfiguration {

  @Bean
  SnowflakeIdGenerator reservationIdGenerator(
      @Value("${alop.reservation.worker-id:33}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  ReservationService reservationService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new ReservationService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(AssetVerificationClient.class)
  AssetVerificationClient assetVerificationClient(
      @Value("${alop.asset.base-url:}") String assetBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    return AssetVerificationClient.http(assetBaseUrl, internalAuthToken);
  }
}
