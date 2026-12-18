package com.company.alop.file.infrastructure.config;

import com.company.alop.file.application.service.FileStorageService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class FileServiceConfiguration {

  @Bean
  FileStorageService fileStorageService(DataSource dataSource) {
    return new FileStorageService(dataSource);
  }
}
