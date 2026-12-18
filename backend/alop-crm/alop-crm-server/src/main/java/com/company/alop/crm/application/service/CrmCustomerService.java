package com.company.alop.crm.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, tenant-scoped CRM Lead, Customer, Contact & Ownership Transfer service.
 * Never uses SELECT ... FOR UPDATE; ownership transfers use optimistic CAS on customer.version.
 */
public class CrmCustomerService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public CrmCustomerService(DataSource dataSource) {
    this(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet, Clock.systemUTC());
  }

  public CrmCustomerService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record CustomerRecord(
      long id, long tenantId, String customerNo, String customerType, String customerName,
      Long ownerUserId, String status, int version) {
  }

  public long createLead(long tenantId, String leadNo, String source, String name, Long ownerUserId)
      throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO crm_lead (id, tenant_id, lead_no, source, name, owner_user_id, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, 'NEW', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, leadNo.trim());
      ps.setString(4, source.trim());
      ps.setString(5, name);
      if (ownerUserId == null) {
        ps.setNull(6, Types.BIGINT);
      } else {
        ps.setLong(6, ownerUserId);
      }
      ps.setTimestamp(7, Timestamp.from(now));
      ps.setTimestamp(8, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  public CustomerRecord createCustomer(
      long tenantId, String customerNo, String customerType, String customerName, Long ownerUserId)
      throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO customer (id, tenant_id, customer_no, customer_type, customer_name, owner_user_id, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, customerNo.trim());
      ps.setString(4, customerType.trim());
      ps.setString(5, customerName.trim());
      if (ownerUserId == null) {
        ps.setNull(6, Types.BIGINT);
      } else {
        ps.setLong(6, ownerUserId);
      }
      ps.setTimestamp(7, Timestamp.from(now));
      ps.setTimestamp(8, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new CustomerRecord(id, tenantId, customerNo.trim(), customerType.trim(), customerName.trim(),
        ownerUserId, "ACTIVE", 0);
  }

  public Optional<CustomerRecord> findCustomer(long tenantId, long customerId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, customer_no, customer_type, customer_name, owner_user_id, status, version "
                 + "FROM customer WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, customerId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return Optional.empty();
        }
        long ownerRaw = rs.getLong("owner_user_id");
        Long owner = rs.wasNull() ? null : ownerRaw;
        return Optional.of(new CustomerRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("customer_no"),
            rs.getString("customer_type"), rs.getString("customer_name"),
            owner, rs.getString("status"), rs.getInt("version")));
      }
    }
  }

  public void transferCustomerOwnership(
      long tenantId, long customerId, int expectedVersion, long newOwnerId, String reason, long actorUserId)
      throws SQLException {
    CustomerRecord current = findCustomer(tenantId, customerId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE customer SET owner_user_id = ?, version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND version = ?")) {
          ps.setLong(1, newOwnerId);
          ps.setTimestamp(2, Timestamp.from(now));
          ps.setLong(3, tenantId);
          ps.setLong(4, customerId);
          ps.setInt(5, expectedVersion);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO customer_ownership_history "
                + "(id, tenant_id, customer_id, old_owner_id, new_owner_id, reason, changed_by, changed_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
          ps.setLong(1, idGenerator.getAsLong());
          ps.setLong(2, tenantId);
          ps.setLong(3, customerId);
          if (current.ownerUserId() == null) {
            ps.setNull(4, Types.BIGINT);
          } else {
            ps.setLong(4, current.ownerUserId());
          }
          ps.setLong(5, newOwnerId);
          ps.setString(6, reason);
          ps.setLong(7, actorUserId);
          ps.setTimestamp(8, Timestamp.from(now));
          ps.executeUpdate();
        }
        conn.commit();
        committed = true;
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) {
          conn.setAutoCommit(prev);
        }
      }
    }
  }
}
