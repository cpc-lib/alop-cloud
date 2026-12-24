package com.company.alop.search.infrastructure.persistence.repository;

import com.company.alop.search.domain.repository.SearchDocumentRepository;
import com.company.alop.search.infrastructure.persistence.entity.SearchDocumentEntity;
import com.company.alop.search.infrastructure.persistence.mapper.SearchDocumentMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.LongSupplier;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis-Plus + XML repository for {@code alop_search.search_document}.
 * Uses conditional INSERT + duplicate-key CAS UPDATE guarded by monotonic {@code source_version}
 * via {@link SearchDocumentMapper} and {@code mapper/SearchDocumentMapper.xml}.
 */
public class MyBatisSearchDocumentRepository implements SearchDocumentRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public MyBatisSearchDocumentRepository(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public void upsert(SearchIndexDocument doc, boolean requireNewerVersion) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      upsertWithMapper(session.getMapper(SearchDocumentMapper.class), doc, requireNewerVersion);
    }
  }

  /**
   * Executes the upsert inside a caller-owned {@link Connection} transaction (for example
   * {@code JdbcInboxDeduplicator.consume(...)}) without committing or closing {@code conn}.
   */
  public boolean upsert(Connection conn, SearchIndexDocument doc, boolean requireNewerVersion) {
    Objects.requireNonNull(conn, "conn must not be null");
    var config = sqlSessionFactory.getConfiguration();
    var tx = new org.apache.ibatis.transaction.jdbc.JdbcTransaction(conn);
    var executor = config.newExecutor(tx, org.apache.ibatis.session.ExecutorType.SIMPLE);
    SqlSession session = new org.apache.ibatis.session.defaults.DefaultSqlSession(config, executor, false);
    // Do NOT commit or close caller-owned Connection; JdbcInboxDeduplicator owns tx lifecycle.
    return upsertWithMapper(session.getMapper(SearchDocumentMapper.class), doc, requireNewerVersion);
  }

  private boolean upsertWithMapper(
      SearchDocumentMapper mapper, SearchIndexDocument doc, boolean requireNewerVersion) {
    Objects.requireNonNull(doc, "doc must not be null");
    if (doc.tenantId() <= 0 || doc.docId() <= 0 || doc.docType() == null || doc.docType().isBlank()) {
      throw new IllegalArgumentException("tenantId, docType, and docId are required");
    }
    String normType = doc.docType().trim().toUpperCase(Locale.ROOT);
    String safeTitle = truncate(doc.title() == null ? "" : doc.title().trim(), 512);
    String safeStatus = truncate(
        doc.status() == null || doc.status().isBlank() ? "ACTIVE" : doc.status().trim().toUpperCase(Locale.ROOT),
        32);
    String safeEventId = doc.sourceEventId() == null ? null : truncate(doc.sourceEventId().trim(), 64);
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

    int updated = mapper.updateByNaturalKey(
        doc.tenantId(), normType, doc.docId(), safeTitle, doc.keywords(),
        safeStatus, safeEventId, doc.sourceVersion(), now, requireNewerVersion);
    if (updated > 0) {
      return true;
    }
    if (mapper.existsByNaturalKey(doc.tenantId(), normType, doc.docId()) != null) {
      // Existing row has a strictly newer source_version; ignore stale event cleanly.
      return false;
    }
    SearchDocumentEntity entity = new SearchDocumentEntity();
    entity.setId(idGenerator.getAsLong());
    entity.setTenantId(doc.tenantId());
    entity.setDocType(normType);
    entity.setDocId(doc.docId());
    entity.setTitle(safeTitle);
    entity.setKeywords(doc.keywords());
    entity.setStatus(safeStatus);
    entity.setSourceEventId(safeEventId);
    entity.setSourceVersion(doc.sourceVersion());
    entity.setUpdatedAt(now);
    try {
      mapper.insertDocument(entity);
      return true;
    } catch (RuntimeException dup) {
      if (isDuplicateKey(dup)) {
        return mapper.updateByNaturalKey(
            doc.tenantId(), normType, doc.docId(), safeTitle, doc.keywords(),
            safeStatus, safeEventId, doc.sourceVersion(), now, requireNewerVersion) > 0;
      }
      throw dup;
    }
  }

  @Override
  public List<SearchIndexDocument> search(long tenantId, String docType, String query, int limit) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    int boundedLimit = Math.max(1, Math.min(limit, 500));
    String normType = (docType == null || docType.isBlank()) ? null : docType.trim().toUpperCase(Locale.ROOT);
    String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    String likePattern = q.isEmpty() ? null : ("%" + escapeLike(q) + "%");

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<SearchDocumentEntity> rows =
          session.getMapper(SearchDocumentMapper.class).searchDocuments(tenantId, normType, likePattern, boundedLimit);
      return rows.stream()
          .map(r -> new SearchIndexDocument(
              r.getTenantId(),
              r.getDocType(),
              r.getDocId(),
              r.getTitle(),
              r.getKeywords(),
              r.getStatus(),
              r.getSourceEventId(),
              r.getSourceVersion() == null ? 0L : r.getSourceVersion()))
          .toList();
    }
  }

  private static String escapeLike(String input) {
    return input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  private static boolean isDuplicateKey(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        int code = sqlEx.getErrorCode();
        String state = sqlEx.getSQLState();
        if (code == 1062 || code == 23505 || "23505".equals(state)) {
          return true;
        }
      }
      cur = cur.getCause();
    }
    return false;
  }

  private static String truncate(String value, int maxLen) {
    return value.length() <= maxLen ? value : value.substring(0, maxLen);
  }
}
