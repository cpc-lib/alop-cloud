package com.company.alop.tenant.application.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Lock-free optimistic-CAS batch service transitioning overdue {@code ACTIVE} tenants
 * ({@code expires_at <= now}) to {@code EXPIRED}. Never uses {@code SELECT ... FOR UPDATE}.
 */
public final class TenantExpiryService {

  private final DataSource dataSource;
  private final Clock clock;

  public TenantExpiryService(DataSource dataSource, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public int expireOverdueTenants(int batchSize) throws SQLException {
    int limit = Math.max(1, Math.min(batchSize, 500));
    Instant now = clock.instant();
    Timestamp nowTs = Timestamp.from(now);
    record Candidate(long id, int version) {}
    List<Candidate> candidates = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, version FROM tenant "
                 + "WHERE status = 'ACTIVE' AND expires_at IS NOT NULL AND expires_at <= ? "
                 + "ORDER BY expires_at ASC, id ASC LIMIT ?")) {
      ps.setTimestamp(1, nowTs);
      ps.setInt(2, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          candidates.add(new Candidate(rs.getLong("id"), rs.getInt("version")));
        }
      }
    }
    int expired = 0;
    for (Candidate c : candidates) {
      try (Connection conn = dataSource.getConnection();
           PreparedStatement upd = conn.prepareStatement(
               "UPDATE tenant SET status = 'EXPIRED', version = version + 1, updated_at = ? "
                   + "WHERE id = ? AND status = 'ACTIVE' AND version = ? "
                   + "AND expires_at IS NOT NULL AND expires_at <= ?")) {
        upd.setTimestamp(1, nowTs);
        upd.setLong(2, c.id());
        upd.setInt(3, c.version());
        upd.setTimestamp(4, nowTs);
        if (upd.executeUpdate() == 1) {
          expired++;
        }
      }
    }
    return expired;
  }
}
