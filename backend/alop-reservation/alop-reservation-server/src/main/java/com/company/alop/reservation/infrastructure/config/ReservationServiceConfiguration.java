package com.company.alop.reservation.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.reservation.application.service.ReservationService;
import com.company.alop.reservation.infrastructure.client.AssetVerificationClient;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ReservationServiceConfiguration {

  @Bean
  SnowflakeIdGenerator reservationIdGenerator(
      @Value("${alop.reservation.worker-id:33}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  ReservationService reservationService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new ReservationService(dataSource, ids::nextId, Clock.systemUTC());
  }

  @Bean
  AssetVerificationClient assetVerificationClient(
      @Value("${alop.asset.base-url:}") String assetBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    return AssetVerificationClient.http(assetBaseUrl, internalAuthToken);
  }
}
