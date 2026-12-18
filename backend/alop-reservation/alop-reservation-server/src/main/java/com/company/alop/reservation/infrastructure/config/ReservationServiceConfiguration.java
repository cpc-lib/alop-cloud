package com.company.alop.reservation.infrastructure.config;

import com.company.alop.reservation.application.service.ReservationService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ReservationServiceConfiguration {

  @Bean
  ReservationService reservationService(DataSource dataSource) {
    return new ReservationService(dataSource);
  }
}
