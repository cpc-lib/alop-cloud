package com.company.alop.tax.infrastructure.persistence.repository;

import com.company.alop.tax.domain.repository.TaxCategoryRepository;
import com.company.alop.tax.domain.taxcategory.TaxCategory;
import com.company.alop.tax.infrastructure.persistence.converter.TaxCategoryPersistenceConverter;
import com.company.alop.tax.infrastructure.persistence.entity.TaxCategoryEntity;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Lock-free JDBC adapter implementing {@link TaxCategoryRepository} against {@code tax_category}.
 */
public class JdbcTaxCategoryRepository implements TaxCategoryRepository {

  private final DataSource dataSource;
  private final Clock clock;

  public JdbcTaxCategoryRepository(DataSource dataSource, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<TaxCategory> findByCode(long tenantId, String categoryCode) {
    String sql = "SELECT id, tenant_id, category_code, category_name, status, created_at, updated_at "
        + "FROM tax_category WHERE tenant_id IN (?, 0) AND category_code = ? "
        + "ORDER BY tenant_id DESC LIMIT 1";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setString(2, categoryCode);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapCategory(rs)) : Optional.empty();
      }
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to load tax category by code", ex);
    }
  }

  @Override
  public Optional<TaxCategory> findById(long tenantId, long categoryId) {
    String sql = "SELECT id, tenant_id, category_code, category_name, status, created_at, updated_at "
        + "FROM tax_category WHERE tenant_id = ? AND id = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, categoryId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(mapCategory(rs)) : Optional.empty();
      }
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to load tax category by id", ex);
    }
  }

  @Override
  public List<TaxCategory> listVisibleToTenant(long tenantId) {
    String sql = "SELECT id, tenant_id, category_code, category_name, status, created_at, updated_at "
        + "FROM tax_category WHERE tenant_id IN (?, 0) ORDER BY tenant_id ASC, category_code ASC";
    List<TaxCategory> result = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          result.add(mapCategory(rs));
        }
      }
      return result;
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to list visible tax categories", ex);
    }
  }

  @Override
  public void save(TaxCategory category) {
    Objects.requireNonNull(category, "category must not be null");
    TaxCategoryEntity entity = TaxCategoryPersistenceConverter.toEntity(category, clock.instant());
    String sql = "INSERT INTO tax_category (id, tenant_id, category_code, category_name, status, created_at, updated_at) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, entity.id());
      ps.setLong(2, entity.tenantId());
      ps.setString(3, entity.categoryCode());
      ps.setString(4, entity.categoryName());
      ps.setString(5, entity.status());
      ps.setTimestamp(6, Timestamp.valueOf(entity.createdAt()));
      ps.setTimestamp(7, Timestamp.valueOf(entity.updatedAt()));
      ps.executeUpdate();
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to save tax category", ex);
    }
  }

  @Override
  public boolean updateActiveStatus(long tenantId, long categoryId, boolean active) {
    String sql = "UPDATE tax_category SET status = ?, updated_at = ? WHERE tenant_id = ? AND id = ?";
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setString(1, active ? "ACTIVE" : "INACTIVE");
      ps.setTimestamp(2, Timestamp.valueOf(now));
      ps.setLong(3, tenantId);
      ps.setLong(4, categoryId);
      return ps.executeUpdate() == 1;
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to update tax category status", ex);
    }
  }

  private static TaxCategory mapCategory(ResultSet rs) throws SQLException {
    TaxCategoryEntity entity = new TaxCategoryEntity(
        rs.getLong("id"),
        rs.getLong("tenant_id"),
        rs.getString("category_code"),
        rs.getString("category_name"),
        rs.getString("status"),
        rs.getTimestamp("created_at").toLocalDateTime(),
        rs.getTimestamp("updated_at").toLocalDateTime());
    return TaxCategoryPersistenceConverter.toDomain(entity);
  }
}
