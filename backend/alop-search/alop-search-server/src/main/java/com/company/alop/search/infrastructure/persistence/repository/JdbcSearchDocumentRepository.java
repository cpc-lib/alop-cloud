package com.company.alop.search.infrastructure.persistence.repository;

import com.company.alop.search.domain.repository.SearchDocumentRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free JDBC repository for {@code alop_search.search_document}.
 * Uses conditional INSERT + duplicate-key CAS UPDATE guarded by monotonic {@code source_version}
 * so stale out-of-order events never overwrite newer search projections.
 */
public class JdbcSearchDocumentRepository implements SearchDocumentRepository {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public JdbcSearchDocumentRepository(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public void upsert(SearchIndexDocument doc, boolean requireNewerVersion) {
    try (Connection conn = dataSource.getConnection()) {
      upsert(conn, doc, requireNewerVersion);
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to persist search document", ex);
    }
  }

  public boolean upsert(Connection conn, SearchIndexDocument doc, boolean requireNewerVersion)
      throws SQLException {
    Objects.requireNonNull(conn, "conn must not be null");
    Objects.requireNonNull(doc, "doc must not be null");
    if (doc.tenantId() <= 0 || doc.docId() <= 0 || doc.docType() == null || doc.docType().isBlank()) {
      throw new IllegalArgumentException("tenantId, docType, and docId are required");
    }
    String normType = doc.docType().trim().toUpperCase(Locale.ROOT);
    String safeTitle = truncate(doc.title() == null ? "" : doc.title().trim(), 512);
    String safeStatus = truncate(doc.status() == null || doc.status().isBlank() ? "ACTIVE" : doc.status().trim().toUpperCase(Locale.ROOT), 32);
    String safeEventId = doc.sourceEventId() == null ? null : truncate(doc.sourceEventId().trim(), 64);
    Instant now = clock.instant();

    int updated = executeConditionalUpdate(
        conn, doc.tenantId(), normType, doc.docId(), safeTitle, doc.keywords(),
        safeStatus, safeEventId, doc.sourceVersion(), now, requireNewerVersion);
    if (updated > 0) {
      return true;
    }
    if (exists(conn, doc.tenantId(), normType, doc.docId())) {
      // Existing row has a strictly newer source_version; ignore stale event cleanly.
      return false;
    }
    try (PreparedStatement ins = conn.prepareStatement(
        "INSERT INTO search_document (id, tenant_id, doc_type, doc_id, title, keywords, status, "
            + "source_event_id, source_version, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
      ins.setLong(1, idGenerator.getAsLong());
      ins.setLong(2, doc.tenantId());
      ins.setString(3, normType);
      ins.setLong(4, doc.docId());
      ins.setString(5, safeTitle);
      ins.setString(6, doc.keywords());
      ins.setString(7, safeStatus);
      ins.setString(8, safeEventId);
      ins.setLong(9, doc.sourceVersion());
      ins.setTimestamp(10, Timestamp.from(now));
      ins.executeUpdate();
      return true;
    } catch (SQLException dup) {
      if (isDuplicateKey(dup)) {
        return executeConditionalUpdate(
            conn, doc.tenantId(), normType, doc.docId(), safeTitle, doc.keywords(),
            safeStatus, safeEventId, doc.sourceVersion(), now, requireNewerVersion) > 0;
      }
      throw dup;
    }
  }

  private int executeConditionalUpdate(
      Connection conn, long tenantId, String docType, long docId, String title, String keywords,
      String status, String sourceEventId, long sourceVersion, Instant now, boolean requireNewerVersion)
      throws SQLException {
    String sql = "UPDATE search_document SET title = ?, keywords = ?, status = ?, "
        + "source_event_id = ?, source_version = ?, updated_at = ? "
        + "WHERE tenant_id = ? AND doc_type = ? AND doc_id = ?"
        + (requireNewerVersion ? " AND source_version <= ?" : "");
    try (PreparedStatement upd = conn.prepareStatement(sql)) {
      upd.setString(1, title);
      upd.setString(2, keywords);
      upd.setString(3, status);
      upd.setString(4, sourceEventId);
      upd.setLong(5, sourceVersion);
      upd.setTimestamp(6, Timestamp.from(now));
      upd.setLong(7, tenantId);
      upd.setString(8, docType);
      upd.setLong(9, docId);
      if (requireNewerVersion) {
        upd.setLong(10, sourceVersion);
      }
      return upd.executeUpdate();
    }
  }

  private boolean exists(Connection conn, long tenantId, String docType, long docId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT 1 FROM search_document WHERE tenant_id = ? AND doc_type = ? AND doc_id = ?")) {
      ps.setLong(1, tenantId);
      ps.setString(2, docType);
      ps.setLong(3, docId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  @Override
  public List<SearchIndexDocument> search(long tenantId, String docType, String query, int limit) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    int boundedLimit = Math.max(1, Math.min(limit, 500));
    StringBuilder sql = new StringBuilder(
        "SELECT tenant_id, doc_type, doc_id, title, keywords, status, source_event_id, source_version "
            + "FROM search_document WHERE tenant_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (docType != null && !docType.isBlank()) {
      sql.append(" AND doc_type = ?");
      params.add(docType.trim().toUpperCase(Locale.ROOT));
    }
    String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    if (!q.isEmpty()) {
      String pattern = "%" + escapeLike(q) + "%";
      sql.append(" AND (LOWER(title) LIKE ? ESCAPE '\\' OR LOWER(COALESCE(keywords, '')) LIKE ? ESCAPE '\\')");
      params.add(pattern);
      params.add(pattern);
    }
    sql.append(" ORDER BY updated_at DESC, id DESC LIMIT ?");
    params.add(boundedLimit);

    List<SearchIndexDocument> results = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          results.add(new SearchIndexDocument(
              rs.getLong("tenant_id"),
              rs.getString("doc_type"),
              rs.getLong("doc_id"),
              rs.getString("title"),
              rs.getString("keywords"),
              rs.getString("status"),
              rs.getString("source_event_id"),
              rs.getLong("source_version")));
        }
      }
      return List.copyOf(results);
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to search documents", ex);
    }
  }

  private static String escapeLike(String input) {
    return input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  private static boolean isDuplicateKey(SQLException ex) {
    int code = ex.getErrorCode();
    String state = ex.getSQLState();
    return code == 1062 || code == 23505 || "23505".equals(state);
  }

  private static String truncate(String value, int maxLen) {
    return value.length() <= maxLen ? value : value.substring(0, maxLen);
  }
}
