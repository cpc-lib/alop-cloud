package com.company.alop.search.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.search.application.service.TenantSearchIndexService;
import com.company.alop.search.infrastructure.integration.ElasticsearchListingIndexGateway;
import com.company.alop.search.infrastructure.integration.InMemoryListingSearchGateway;
import com.company.alop.search.infrastructure.integration.SearchListingGateway;
import com.company.alop.search.infrastructure.persistence.repository.MyBatisSearchDocumentRepository;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.search.infrastructure.persistence.mapper")
public class SearchServiceConfiguration {

  @Bean
  SnowflakeIdGenerator searchIdGenerator(@Value("${alop.search.worker-id:36}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  MyBatisSearchDocumentRepository searchDocumentRepository(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new MyBatisSearchDocumentRepository(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  TenantSearchIndexService tenantSearchIndexService(MyBatisSearchDocumentRepository repository) {
    return new TenantSearchIndexService(repository);
  }

  @Bean
  SearchListingGateway searchListingGateway(
      @Value("${alop.search.es.enabled:false}") boolean esEnabled,
      @Value("${alop.search.es.base-url:}") String esBaseUrl,
      @Value("${alop.search.es.index-alias:alop_listing_read}") String indexAlias,
      @Value("${alop.search.es.api-key:}") String apiKey) {
    if (esEnabled && esBaseUrl != null && !esBaseUrl.isBlank()) {
      return new ElasticsearchListingIndexGateway(esBaseUrl, indexAlias, apiKey);
    }
    return new InMemoryListingSearchGateway();
  }
}
