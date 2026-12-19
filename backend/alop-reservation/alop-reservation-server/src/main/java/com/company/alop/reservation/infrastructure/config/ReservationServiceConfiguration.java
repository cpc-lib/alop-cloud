package com.company.alop.reservation.infrastructure.config;

import com.company.alop.reservation.application.service.ReservationService;
import com.company.alop.reservation.infrastructure.client.AssetVerificationClient;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ReservationServiceConfiguration {

  @Bean
  ReservationService reservationService(DataSource dataSource) {
    return new ReservationService(dataSource);
  }

  @Bean
  AssetVerificationClient assetVerificationClient(
      @Value("${alop.asset.base-url:}") String assetBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    return AssetVerificationClient.http(assetBaseUrl, internalAuthToken);
  }
}
