package com.company.alop.crm.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeSqlBuilder;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
import com.company.alop.framework.datascope.DataScopeType;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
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
  private final DataScopeTargetResolver targetResolver;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(19);

  public CrmCustomerService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC(), null);
  }

  public CrmCustomerService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public CrmCustomerService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, DataScopeTargetResolver targetResolver) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.targetResolver = targetResolver;
  }

  public record CustomerRecord(
      long id, long tenantId, String customerNo, String customerType, String customerName,
      Long ownerUserId, String status, int version) {
  }

  public record OpportunityRecord(
      long opportunityId, long tenantId, String opportunityNo, long customerId,
      String opportunityType, String stage, int version) {
  }

  public record QuotationItemCmd(
      long resourceUnitId, long offeringId, Instant startTime, Instant endTime,
      BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount) {
  }

  public record QuotationResult(
      long quotationId, String quotationNo, long quotationVersionId, int versionNo,
      BigDecimal subtotalAmount, BigDecimal totalAmount, String status) {
  }

  public record QuotationVersionState(long quotationId, int versionNo, String status) {
  }

  public static final ErrorDefinition CRM_RESOURCE_NOT_FOUND =
      new ErrorDefinition("CRM_RESOURCE_NOT_FOUND", 404, false, "CRM resource not found");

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
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, customer_no, customer_type, customer_name, owner_user_id, status, version "
            + "FROM customer WHERE tenant_id = ? AND id = ?");
    java.util.List<Object> params = new java.util.ArrayList<>();
    params.add(tenantId);
    params.add(customerId);
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds != null && ds.tenantId() == tenantId) {
      List<Long> allowedOrgIds = List.of();
      List<Long> allowedTeamIds = List.of();
      if (targetResolver != null && (ds.scopeType() == DataScopeType.ORG_ONLY
          || ds.scopeType() == DataScopeType.ORG_AND_SUB
          || ds.scopeType() == DataScopeType.TEAM)) {
        DataScopeTargetResolver.ResolvedTargets resolved = targetResolver.resolve(ds);
        if (resolved != null) {
          allowedOrgIds = resolved.allowedOrgIds();
          allowedTeamIds = resolved.allowedTeamIds();
        }
      }
      DataScopeSqlBuilder.SqlPredicate pred = DataScopeSqlBuilder.buildScopedPredicate(
          ds, null, "owner_team_id", "owner_user_id", allowedOrgIds, allowedTeamIds);
      sql.append(" AND ").append(pred.sql());
      params.addAll(pred.params());
    }
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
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

  public OpportunityRecord createOpportunity(
      long tenantId,
      String opportunityNo,
      long customerId,
      String opportunityType,
      Instant expectedStart,
      Instant expectedEnd,
      Long ownerUserId) throws SQLException {
    if (opportunityType == null || opportunityType.isBlank()) {
      throw new IllegalArgumentException("opportunityType must not be blank");
    }
    findCustomer(tenantId, customerId)
        .orElseThrow(() -> new BusinessException(CRM_RESOURCE_NOT_FOUND));
    long id = idGenerator.getAsLong();
    String resolvedNo = (opportunityNo == null || opportunityNo.isBlank())
        ? "OPP-" + id : opportunityNo.trim();
    String resolvedType = opportunityType.trim();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO opportunity (id, tenant_id, opportunity_no, customer_id, opportunity_type, "
                 + "expected_start, expected_end, owner_user_id, stage, stage_enter_at, version) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'QUALIFIED', ?, 0)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, resolvedNo);
      ps.setLong(4, customerId);
      ps.setString(5, resolvedType);
      ps.setTimestamp(6, expectedStart == null ? null : Timestamp.from(expectedStart));
      ps.setTimestamp(7, expectedEnd == null ? null : Timestamp.from(expectedEnd));
      if (ownerUserId == null) {
        ps.setNull(8, Types.BIGINT);
      } else {
        ps.setLong(8, ownerUserId);
      }
      ps.setTimestamp(9, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new OpportunityRecord(id, tenantId, resolvedNo, customerId, resolvedType, "QUALIFIED", 0);
  }

  public QuotationResult createQuotation(
      long tenantId,
      String quotationNo,
      long customerId,
      long opportunityId,
      Instant validUntil,
      String currency,
      BigDecimal discountAmount,
      BigDecimal depositAmount,
      Integer billingCycleMonths,
      long createdBy,
      List<QuotationItemCmd> items) throws SQLException {
    if (items == null || items.isEmpty()) {
      throw new IllegalArgumentException("items must not be empty");
    }
    findCustomer(tenantId, customerId)
        .orElseThrow(() -> new BusinessException(CRM_RESOURCE_NOT_FOUND));
    Instant now = clock.instant();
    Instant resolvedValidUntil = validUntil != null ? validUntil : now.plusSeconds(7 * 86400L);
    String resolvedCurrency = (currency == null || currency.isBlank()) ? "CNY" : currency.trim().toUpperCase();
    BigDecimal headerDiscount = discountAmount != null ? discountAmount : BigDecimal.ZERO;
    BigDecimal resolvedDeposit = depositAmount != null ? depositAmount : BigDecimal.ZERO;

    BigDecimal subtotal = BigDecimal.ZERO;
    for (QuotationItemCmd item : items) {
      BigDecimal qty = item.quantity() != null ? item.quantity() : BigDecimal.ONE;
      BigDecimal lineGross = qty.multiply(item.unitPrice());
      BigDecimal lineDisc = item.discountAmount() != null ? item.discountAmount() : BigDecimal.ZERO;
      subtotal = subtotal.add(lineGross.subtract(lineDisc));
    }
    BigDecimal total = subtotal.subtract(headerDiscount).max(BigDecimal.ZERO);

    long quotationId = idGenerator.getAsLong();
    long quotationVersionId = idGenerator.getAsLong();
    String resolvedNo = (quotationNo == null || quotationNo.isBlank())
        ? "QT-" + quotationId : quotationNo.trim();

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO quotation (id, tenant_id, quotation_no, customer_id, opportunity_id, "
                + "current_version_no, status, version) VALUES (?, ?, ?, ?, ?, 1, 'DRAFT', 0)")) {
          ps.setLong(1, quotationId);
          ps.setLong(2, tenantId);
          ps.setString(3, resolvedNo);
          ps.setLong(4, customerId);
          ps.setLong(5, opportunityId);
          ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO quotation_version (id, tenant_id, quotation_id, version_no, currency, valid_from, "
                + "valid_until, subtotal_amount, discount_amount, total_amount, deposit_amount, "
                + "billing_cycle_months, status, created_by, created_at) "
                + "VALUES (?, ?, ?, 1, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?)")) {
          ps.setLong(1, quotationVersionId);
          ps.setLong(2, tenantId);
          ps.setLong(3, quotationId);
          ps.setString(4, resolvedCurrency);
          ps.setTimestamp(5, Timestamp.from(now));
          ps.setTimestamp(6, Timestamp.from(resolvedValidUntil));
          ps.setBigDecimal(7, subtotal);
          ps.setBigDecimal(8, headerDiscount);
          ps.setBigDecimal(9, total);
          ps.setBigDecimal(10, resolvedDeposit);
          if (billingCycleMonths == null) {
            ps.setNull(11, Types.INTEGER);
          } else {
            ps.setInt(11, billingCycleMonths);
          }
          ps.setLong(12, createdBy);
          ps.setTimestamp(13, Timestamp.from(now));
          ps.executeUpdate();
        }
        for (QuotationItemCmd item : items) {
          BigDecimal qty = item.quantity() != null ? item.quantity() : BigDecimal.ONE;
          BigDecimal lineDisc = item.discountAmount() != null ? item.discountAmount() : BigDecimal.ZERO;
          BigDecimal finalAmt = qty.multiply(item.unitPrice()).subtract(lineDisc);
          try (PreparedStatement ps = conn.prepareStatement(
              "INSERT INTO quotation_item (id, tenant_id, quotation_version_id, resource_unit_id, "
                  + "offering_id, start_time, end_time, quantity, unit_price, discount_amount, final_amount) "
                  + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, idGenerator.getAsLong());
            ps.setLong(2, tenantId);
            ps.setLong(3, quotationVersionId);
            ps.setLong(4, item.resourceUnitId());
            ps.setLong(5, item.offeringId());
            ps.setTimestamp(6, Timestamp.from(item.startTime()));
            ps.setTimestamp(7, Timestamp.from(item.endTime()));
            ps.setBigDecimal(8, qty);
            ps.setBigDecimal(9, item.unitPrice());
            ps.setBigDecimal(10, lineDisc);
            ps.setBigDecimal(11, finalAmt);
            ps.executeUpdate();
          }
        }
        conn.commit();
        committed = true;
        return new QuotationResult(quotationId, resolvedNo, quotationVersionId, 1, subtotal, total, "DRAFT");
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

  public QuotationVersionState sendQuotationVersion(long tenantId, long quotationId, int versionNo)
      throws SQLException {
    return transitionQuotationVersion(tenantId, quotationId, versionNo, List.of("DRAFT"), "SENT");
  }

  public QuotationVersionState acceptQuotationVersion(long tenantId, long quotationId, int versionNo)
      throws SQLException {
    return transitionQuotationVersion(tenantId, quotationId, versionNo, List.of("DRAFT", "SENT"), "ACCEPTED");
  }

  private QuotationVersionState transitionQuotationVersion(
      long tenantId, long quotationId, int versionNo, List<String> allowedFrom, String targetStatus)
      throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        Integer quotationVersion = null;
        try (PreparedStatement ps = conn.prepareStatement(
            "SELECT version FROM quotation WHERE tenant_id = ? AND id = ?")) {
          ps.setLong(1, tenantId);
          ps.setLong(2, quotationId);
          try (ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
              quotationVersion = rs.getInt("version");
            }
          }
        }
        if (quotationVersion == null) {
          conn.rollback();
          throw new BusinessException(CRM_RESOURCE_NOT_FOUND);
        }

        String placeholders = String.join(", ", java.util.Collections.nCopies(allowedFrom.size(), "?"));
        int verUpdated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE quotation_version SET status = ? WHERE tenant_id = ? AND quotation_id = ? "
                + "AND version_no = ? AND status IN (" + placeholders + ")")) {
          int idx = 1;
          ps.setString(idx++, targetStatus);
          ps.setLong(idx++, tenantId);
          ps.setLong(idx++, quotationId);
          ps.setInt(idx++, versionNo);
          for (String s : allowedFrom) {
            ps.setString(idx++, s);
          }
          verUpdated = ps.executeUpdate();
        }
        if (verUpdated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }

        int qUpdated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE quotation SET status = ?, version = version + 1 "
                + "WHERE tenant_id = ? AND id = ? AND version = ?")) {
          ps.setString(1, targetStatus);
          ps.setLong(2, tenantId);
          ps.setLong(3, quotationId);
          ps.setInt(4, quotationVersion);
          qUpdated = ps.executeUpdate();
        }
        if (qUpdated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        conn.commit();
        committed = true;
        return new QuotationVersionState(quotationId, versionNo, targetStatus);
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
