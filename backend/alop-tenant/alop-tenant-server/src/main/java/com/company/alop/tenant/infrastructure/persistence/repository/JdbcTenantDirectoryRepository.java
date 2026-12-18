package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.tenant.api.dto.TenantDirectoryItem;
import com.company.alop.tenant.application.port.TenantDirectoryRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Lock-free batch point query for internal tenant directory metadata.
 */
public class JdbcTenantDirectoryRepository implements TenantDirectoryRepository {

  private final DataSource dataSource;

  public JdbcTenantDirectoryRepository(DataSource dataSource) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  @Override
  public List<TenantDirectoryItem> findByIds(List<Long> tenantIds) throws SQLException {
    if (tenantIds == null || tenantIds.isEmpty()) {
      return List.of();
    }
    String placeholders = String.join(", ", Collections.nCopies(tenantIds.size(), "?"));
    String sql = "SELECT id, tenant_code, tenant_name, status FROM tenant WHERE id IN ("
        + placeholders + ") ORDER BY id ASC";
    List<TenantDirectoryItem> items = new ArrayList<>(tenantIds.size());
    try (Connection connection = dataSource.getConnection();
         PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int i = 0; i < tenantIds.size(); i++) {
        statement.setLong(i + 1, tenantIds.get(i));
      }
      try (ResultSet rs = statement.executeQuery()) {
        while (rs.next()) {
          String status = rs.getString("status");
          if (status == null || status.isBlank()) {
            throw new SQLException("Tenant status is null or blank for tenantId=" + rs.getLong("id"));
          }
          items.add(new TenantDirectoryItem(
              rs.getLong("id"),
              rs.getString("tenant_code"),
              rs.getString("tenant_name"),
              status
          ));
        }
      }
    }
    return List.copyOf(items);
  }
}
