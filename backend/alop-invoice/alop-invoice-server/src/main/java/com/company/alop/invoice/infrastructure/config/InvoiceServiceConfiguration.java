package com.company.alop.invoice.infrastructure.config;

import com.company.alop.invoice.application.service.InvoiceService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class InvoiceServiceConfiguration {

  @Bean
  InvoiceService invoiceService(DataSource dataSource) {
    return new InvoiceService(dataSource);
  }
}
