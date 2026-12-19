package com.company.alop.agreement.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeSqlBuilder;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS service for agreement parties, resource transfers (agreement-extensions.yaml)
 * and parking vehicle bindings (utility-parking.yaml).
 */
public class AgreementExtensionsService {

  public static final ErrorDefinition AGREEMENT_EXT_NOT_FOUND =
      new ErrorDefinition("AGREEMENT_RESOURCE_NOT_FOUND", 404, false, "Agreement extension resource not found");

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(13);

  public AgreementExtensionsService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public AgreementExtensionsService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record AgreementPartyView(
      long id, long tenantId, long agreementId, String partyRole, String partyType,
      Long customerId, Long organizationId, String legalNameSnapshot, String taxNoSnapshot,
      String contactNameSnapshot, String emailMaskedSnapshot, Instant effectiveFrom,
      Instant effectiveTo, String status, int version) {}

  public record ResourceTransferView(
      long id, long tenantId, String transferNo, long agreementId, long customerId,
      long fromResourceUnitId, long toResourceUnitId, Instant requestedEffectiveAt,
      String reasonType, String reason, String status, int version) {}

  public record ParkingVehicleBindingView(
      long id, long tenantId, long agreementId, long agreementItemId,
      long parkingResourceId, long vehicleId, Instant effectiveFrom, Instant effectiveTo,
      String status, int version) {}

  public List<AgreementPartyView> listParties(long tenantId, long agreementId) throws SQLException {
    return queryParties(tenantId, agreementId, false);
  }

  public List<AgreementPartyView> listPartyChanges(long tenantId, long agreementId) throws SQLException {
    return queryParties(tenantId, agreementId, true);
  }

  private List<AgreementPartyView> queryParties(long tenantId, long agreementId, boolean includeAllHistory)
      throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, agreement_id, party_role, party_type, customer_id, organization_id, "
            + "legal_name_snapshot, tax_no_snapshot, contact_name_snapshot, email_masked_snapshot, "
            + "effective_from, effective_to, status, version FROM agreement_party "
            + "WHERE tenant_id = ? AND agreement_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    params.add(agreementId);
    if (!includeAllHistory) {
      sql.append(" AND status = 'ACTIVE'");
    }
    appendDataScope(sql, params, tenantId, "created_by");
    sql.append(" ORDER BY id DESC");
    List<AgreementPartyView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(mapParty(rs));
        }
      }
    }
    return list;
  }

  public AgreementPartyView addParty(
      long tenantId, long agreementId, String partyRole, String partyType, Long customerId,
      Long organizationId, String legalNameSnapshot, String taxNoSnapshot,
      String contactNameSnapshot, String emailSnapshot, Instant effectiveFrom, long operatorId)
      throws SQLException {
    if (partyRole == null || partyRole.isBlank() || partyType == null || partyType.isBlank()
        || legalNameSnapshot == null || legalNameSnapshot.isBlank()) {
      throw new IllegalArgumentException("partyRole, partyType, legalNameSnapshot are required");
    }
    Instant now = clock.instant();
    Instant effFrom = effectiveFrom != null ? effectiveFrom : now;
    long id = idGenerator.getAsLong();
    String maskedEmail = maskEmail(emailSnapshot);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO agreement_party (id, tenant_id, agreement_id, party_role, party_type, customer_id, "
                 + "organization_id, legal_name_snapshot, tax_no_snapshot, contact_name_snapshot, "
                 + "email_masked_snapshot, effective_from, status, source_type, version, created_by, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', 'MANUAL', 0, ?, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setLong(3, agreementId);
      ps.setString(4, partyRole.trim().toUpperCase());
      ps.setString(5, partyType.trim().toUpperCase());
      if (customerId == null) ps.setNull(6, Types.BIGINT); else ps.setLong(6, customerId);
      if (organizationId == null) ps.setNull(7, Types.BIGINT); else ps.setLong(7, organizationId);
      ps.setString(8, legalNameSnapshot.trim());
      ps.setString(9, taxNoSnapshot);
      ps.setString(10, contactNameSnapshot);
      ps.setString(11, maskedEmail);
      ps.setTimestamp(12, Timestamp.from(effFrom));
      ps.setLong(13, operatorId);
      ps.setTimestamp(14, Timestamp.from(now));
      ps.setTimestamp(15, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new AgreementPartyView(
        id, tenantId, agreementId, partyRole.trim().toUpperCase(), partyType.trim().toUpperCase(),
        customerId, organizationId, legalNameSnapshot.trim(), taxNoSnapshot, contactNameSnapshot,
        maskedEmail, effFrom, null, "ACTIVE", 0);
  }

  public AgreementPartyView removeParty(
      long tenantId, long agreementId, long partyId, int expectedVersion, long operatorId) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE agreement_party SET status = 'REMOVED', effective_to = ?, updated_by = ?, updated_at = ?, "
              + "version = version + 1 "
              + "WHERE tenant_id = ? AND agreement_id = ? AND id = ? AND status = 'ACTIVE' AND version = ?")) {
        upd.setTimestamp(1, Timestamp.from(now));
        upd.setLong(2, operatorId);
        upd.setTimestamp(3, Timestamp.from(now));
        upd.setLong(4, tenantId);
        upd.setLong(5, agreementId);
        upd.setLong(6, partyId);
        upd.setInt(7, expectedVersion);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id, tenant_id, agreement_id, party_role, party_type, customer_id, organization_id, "
              + "legal_name_snapshot, tax_no_snapshot, contact_name_snapshot, email_masked_snapshot, "
              + "effective_from, effective_to, status, version FROM agreement_party WHERE tenant_id = ? AND id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, partyId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) throw new BusinessException(AGREEMENT_EXT_NOT_FOUND);
          return mapParty(rs);
        }
      }
    }
  }

  public List<ResourceTransferView> listResourceTransfers(long tenantId, Long agreementId, String status)
      throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, transfer_no, agreement_id, customer_id, from_resource_unit_id, "
            + "to_resource_unit_id, requested_effective_at, reason_type, reason, status, version "
            + "FROM resource_transfer WHERE tenant_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (agreementId != null) {
      sql.append(" AND agreement_id = ?");
      params.add(agreementId);
    }
    if (status != null && !status.isBlank()) {
      sql.append(" AND status = ?");
      params.add(status.trim());
    }
    appendDataScope(sql, params, tenantId, "created_by");
    sql.append(" ORDER BY id DESC");
    List<ResourceTransferView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) list.add(mapTransfer(rs));
      }
    }
    return list;
  }

  private static void appendDataScope(StringBuilder sql, List<Object> params, long tenantId, String ownerColumn) {
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds != null && ds.tenantId() == tenantId) {
      DataScopeSqlBuilder.SqlPredicate pred =
          DataScopeSqlBuilder.buildScopedPredicate(ds, null, null, ownerColumn, List.of(), List.of());
      sql.append(" AND ").append(pred.sql());
      params.addAll(pred.params());
    }
  }

  public ResourceTransferView createResourceTransfer(
      long tenantId, long agreementId, long fromResourceUnitId, long toResourceUnitId,
      Instant requestedEffectiveAt, String reasonType, String reason, long operatorId) throws SQLException {
    if (reasonType == null || reasonType.isBlank() || requestedEffectiveAt == null) {
      throw new IllegalArgumentException("reasonType and requestedEffectiveAt are required");
    }
    Instant now = clock.instant();
    long id = idGenerator.getAsLong();
    String transferNo = "RT-" + id;
    try (Connection conn = dataSource.getConnection()) {
      long customerId = 0L;
      try (PreparedStatement agPs = conn.prepareStatement(
          "SELECT customer_id FROM agreement WHERE tenant_id = ? AND id = ?")) {
        agPs.setLong(1, tenantId);
        agPs.setLong(2, agreementId);
        try (ResultSet rs = agPs.executeQuery()) {
          if (!rs.next()) throw new BusinessException(AGREEMENT_EXT_NOT_FOUND);
          customerId = rs.getLong("customer_id");
        }
      }
      try (PreparedStatement ps = conn.prepareStatement(
          "INSERT INTO resource_transfer (id, tenant_id, transfer_no, agreement_id, customer_id, "
              + "from_resource_unit_id, to_resource_unit_id, requested_effective_at, reason_type, reason, "
              + "status, version, created_by, created_at, updated_at) "
              + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', 0, ?, ?, ?)")) {
        ps.setLong(1, id);
        ps.setLong(2, tenantId);
        ps.setString(3, transferNo);
        ps.setLong(4, agreementId);
        ps.setLong(5, customerId);
        ps.setLong(6, fromResourceUnitId);
        ps.setLong(7, toResourceUnitId);
        ps.setTimestamp(8, Timestamp.from(requestedEffectiveAt));
        ps.setString(9, reasonType.trim().toUpperCase());
        ps.setString(10, reason);
        ps.setLong(11, operatorId);
        ps.setTimestamp(12, Timestamp.from(now));
        ps.setTimestamp(13, Timestamp.from(now));
        ps.executeUpdate();
      }
      return new ResourceTransferView(
          id, tenantId, transferNo, agreementId, customerId, fromResourceUnitId, toResourceUnitId,
          requestedEffectiveAt, reasonType.trim().toUpperCase(), reason, "DRAFT", 0);
    }
  }

  public ResourceTransferView submitResourceTransfer(
      long tenantId, long transferId, String reason, int expectedVersion, long operatorId) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE resource_transfer SET status = 'SUBMITTED', reason = COALESCE(?, reason), "
              + "version = version + 1, updated_by = ?, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND status = 'DRAFT' AND version = ?")) {
        upd.setString(1, reason);
        upd.setLong(2, operatorId);
        upd.setTimestamp(3, Timestamp.from(now));
        upd.setLong(4, tenantId);
        upd.setLong(5, transferId);
        upd.setInt(6, expectedVersion);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id, tenant_id, transfer_no, agreement_id, customer_id, from_resource_unit_id, "
              + "to_resource_unit_id, requested_effective_at, reason_type, reason, status, version "
              + "FROM resource_transfer WHERE tenant_id = ? AND id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, transferId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) throw new BusinessException(AGREEMENT_EXT_NOT_FOUND);
          return mapTransfer(rs);
        }
      }
    }
  }

  public ParkingVehicleBindingView bindParkingVehicle(
      long tenantId, long agreementId, long agreementItemId, long parkingResourceId,
      long vehicleId, Instant effectiveFrom, Instant effectiveTo, long operatorId) throws SQLException {
    Instant now = clock.instant();
    Instant effFrom = effectiveFrom != null ? effectiveFrom : now;
    long id = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO parking_vehicle_binding (id, tenant_id, agreement_id, agreement_item_id, "
                 + "parking_resource_id, vehicle_id, effective_from, effective_to, status, "
                 + "created_by, created_at, updated_at, version) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?, 0)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setLong(3, agreementId);
      ps.setLong(4, agreementItemId);
      ps.setLong(5, parkingResourceId);
      ps.setLong(6, vehicleId);
      ps.setTimestamp(7, Timestamp.from(effFrom));
      ps.setTimestamp(8, effectiveTo == null ? null : Timestamp.from(effectiveTo));
      ps.setLong(9, operatorId);
      ps.setTimestamp(10, Timestamp.from(now));
      ps.setTimestamp(11, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new ParkingVehicleBindingView(
        id, tenantId, agreementId, agreementItemId, parkingResourceId, vehicleId,
        effFrom, effectiveTo, "ACTIVE", 0);
  }

  private static AgreementPartyView mapParty(ResultSet rs) throws SQLException {
    long cust = rs.getLong("customer_id");
    Long customerId = rs.wasNull() ? null : cust;
    long org = rs.getLong("organization_id");
    Long orgId = rs.wasNull() ? null : org;
    Timestamp effTo = rs.getTimestamp("effective_to");
    return new AgreementPartyView(
        rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("agreement_id"),
        rs.getString("party_role"), rs.getString("party_type"), customerId, orgId,
        rs.getString("legal_name_snapshot"), rs.getString("tax_no_snapshot"),
        rs.getString("contact_name_snapshot"), rs.getString("email_masked_snapshot"),
        rs.getTimestamp("effective_from").toInstant(),
        effTo == null ? null : effTo.toInstant(), rs.getString("status"), rs.getInt("version"));
  }

  private static ResourceTransferView mapTransfer(ResultSet rs) throws SQLException {
    return new ResourceTransferView(
        rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("transfer_no"),
        rs.getLong("agreement_id"), rs.getLong("customer_id"),
        rs.getLong("from_resource_unit_id"), rs.getLong("to_resource_unit_id"),
        rs.getTimestamp("requested_effective_at").toInstant(),
        rs.getString("reason_type"), rs.getString("reason"),
        rs.getString("status"), rs.getInt("version"));
  }

  private static String maskEmail(String email) {
    if (email == null || !email.contains("@")) return email;
    int idx = email.indexOf('@');
    if (idx <= 2) return "***" + email.substring(idx);
    return email.substring(0, 2) + "***" + email.substring(idx);
  }
}
