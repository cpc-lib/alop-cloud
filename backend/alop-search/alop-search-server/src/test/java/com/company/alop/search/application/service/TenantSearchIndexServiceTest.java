package com.company.alop.search.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.search.infrastructure.persistence.mapper.SearchDocumentMapper;
import com.company.alop.search.infrastructure.persistence.repository.MyBatisSearchDocumentRepository;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class TenantSearchIndexServiceTest {

  @Test
  void persistsAndIsolatesSearchResultsStrictlyByTenantIdAndEscapesLikeWildcards() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:searchidx_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE search_document (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, doc_type VARCHAR(64) NOT NULL, doc_id BIGINT NOT NULL, title VARCHAR(512) NOT NULL, keywords TEXT NULL, status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE', source_event_id VARCHAR(64) NULL, source_version BIGINT NOT NULL DEFAULT 0, updated_at TIMESTAMP(3) NOT NULL, UNIQUE KEY uk_search_doc (tenant_id, doc_type, doc_id))");
    }

    SqlSessionFactory sessionFactory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(SearchDocumentMapper.class), List.of("mapper/SearchDocumentMapper.xml"));
    AtomicLong ids = new AtomicLong(100L);
    MyBatisSearchDocumentRepository repo = new MyBatisSearchDocumentRepository(sessionFactory, ids::incrementAndGet, Clock.systemUTC());
    TenantSearchIndexService svc = new TenantSearchIndexService(repo);
    svc.upsert(new TenantSearchIndexService.SearchDocument(10L, "RESOURCE", 1L, "Tower A Room 101", "office shanghai 100%"));
    svc.upsert(new TenantSearchIndexService.SearchDocument(20L, "RESOURCE", 2L, "Tower A Room 101", "office shanghai"));
    // Refresh existing document without duplicating row
    svc.upsert(new TenantSearchIndexService.SearchDocument(10L, "RESOURCE", 1L, "Tower A Room 101 VIP", "office shanghai 100%"));

    // Separate service instance backed by same DataSource reads persisted documents (no in-memory state)
    TenantSearchIndexService readerSvc = new TenantSearchIndexService(
        new MyBatisSearchDocumentRepository(sessionFactory, ids::incrementAndGet, Clock.systemUTC()));
    assertEquals(1, readerSvc.search(10L, "RESOURCE", "tower").size());
    assertEquals("Tower A Room 101 VIP", readerSvc.search(10L, "RESOURCE", "tower").get(0).title());
    assertEquals(1L, readerSvc.search(10L, "RESOURCE", "100%").get(0).docId());
    assertTrue(readerSvc.search(10L, "RESOURCE", "%_").isEmpty());
    assertEquals(1, readerSvc.search(20L, "RESOURCE", "tower").size());
    assertEquals(2L, readerSvc.search(20L, "RESOURCE", "tower").get(0).docId());
  }
}
