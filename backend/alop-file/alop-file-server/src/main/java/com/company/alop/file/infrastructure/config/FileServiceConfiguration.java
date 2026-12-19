package com.company.alop.file.infrastructure.config;

import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class FileServiceConfiguration {

  @Bean
  SnowflakeIdGenerator fileIdGenerator(@Value("${alop.file.worker-id:21}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  FileStorageService fileStorageService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new FileStorageService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
