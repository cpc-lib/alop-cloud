package com.company.alop.agreement.application.service;

import com.company.alop.agreement.infrastructure.persistence.mapper.AgreementMapper;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS service for agreement parties, resource transfers (agreement-extensions.yaml)
 * and parking vehicle bindings (utility-parking.yaml).
 */
public class AgreementExtensionsService {

  public static final ErrorDefinition AGREEMENT_EXT_NOT_FOUND =
      new ErrorDefinition("AGREEMENT_RESOURCE_NOT_FOUND", 404, false, "Agreement extension resource not found");

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(13);

  public AgreementExtensionsService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public AgreementExtensionsService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(AgreementMapper.class),
            List.of("mapper/AgreementMapper.xml")),
        idGenerator,
        clock);
  }

  public AgreementExtensionsService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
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

  private List<AgreementPartyView> queryParties(long tenantId, long agreementId, boolean includeAllHistory) {
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    String scopeType = (ds != null && ds.tenantId() == tenantId) ? ds.scopeType().name() : null;
    Long actorUserId = (ds != null && ds.tenantId() == tenantId) ? ds.userId() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(AgreementMapper.class)
          .listParties(tenantId, agreementId, includeAllHistory, scopeType, actorUserId);
      List<AgreementPartyView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(mapParty(r));
      }
      return list;
    }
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
    String normRole = partyRole.trim().toUpperCase();
    String normType = partyType.trim().toUpperCase();
    String normLegal = legalNameSnapshot.trim();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AgreementMapper.class).insertParty(
          id, tenantId, agreementId, normRole, normType, customerId, organizationId,
          normLegal, taxNoSnapshot, contactNameSnapshot, maskedEmail,
          toUtc(effFrom), operatorId, toUtc(now));
    }
    return new AgreementPartyView(
        id, tenantId, agreementId, normRole, normType,
        customerId, organizationId, normLegal, taxNoSnapshot, contactNameSnapshot,
        maskedEmail, effFrom, null, "ACTIVE", 0);
  }

  public AgreementPartyView removeParty(
      long tenantId, long agreementId, long partyId, int expectedVersion, long operatorId) throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AgreementMapper mapper = session.getMapper(AgreementMapper.class);
      if (mapper.removeParty(tenantId, agreementId, partyId, expectedVersion, operatorId, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      Map<String, Object> r = mapper.findParty(tenantId, partyId);
      if (r == null) {
        throw new BusinessException(AGREEMENT_EXT_NOT_FOUND);
      }
      return mapParty(r);
    }
  }

  public List<ResourceTransferView> listResourceTransfers(long tenantId, Long agreementId, String status)
      throws SQLException {
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    String scopeType = (ds != null && ds.tenantId() == tenantId) ? ds.scopeType().name() : null;
    Long actorUserId = (ds != null && ds.tenantId() == tenantId) ? ds.userId() : null;
    String normStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(AgreementMapper.class)
          .listResourceTransfers(tenantId, agreementId, normStatus, scopeType, actorUserId);
      List<ResourceTransferView> list = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        list.add(mapTransfer(r));
      }
      return list;
    }
  }

  public ResourceTransferView createResourceTransfer(
      long tenantId, long agreementId, long fromResourceUnitId, long toResourceUnitId,
      Instant requestedEffectiveAt, String reasonType, String reason, long operatorId) throws SQLException {
    if (reasonType == null || reasonType.isBlank() || requestedEffectiveAt == null) {
      throw new IllegalArgumentException("reasonType and requestedEffectiveAt are required");
    }
    LocalDateTime now = toUtc(clock.instant());
    long id = idGenerator.getAsLong();
    String transferNo = "RT-" + id;
    String normReasonType = reasonType.trim().toUpperCase();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AgreementMapper mapper = session.getMapper(AgreementMapper.class);
      Long customerId = mapper.findAgreementCustomerId(tenantId, agreementId);
      if (customerId == null) {
        throw new BusinessException(AGREEMENT_EXT_NOT_FOUND);
      }
      mapper.insertResourceTransfer(
          id, tenantId, transferNo, agreementId, customerId,
          fromResourceUnitId, toResourceUnitId, toUtc(requestedEffectiveAt),
          normReasonType, reason, operatorId, now);
      return new ResourceTransferView(
          id, tenantId, transferNo, agreementId, customerId, fromResourceUnitId, toResourceUnitId,
          requestedEffectiveAt, normReasonType, reason, "DRAFT", 0);
    }
  }

  public ResourceTransferView submitResourceTransfer(
      long tenantId, long transferId, String reason, int expectedVersion, long operatorId) throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AgreementMapper mapper = session.getMapper(AgreementMapper.class);
      if (mapper.submitResourceTransfer(tenantId, transferId, reason, expectedVersion, operatorId, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      Map<String, Object> r = mapper.findResourceTransfer(tenantId, transferId);
      if (r == null) {
        throw new BusinessException(AGREEMENT_EXT_NOT_FOUND);
      }
      return mapTransfer(r);
    }
  }

  public ParkingVehicleBindingView bindParkingVehicle(
      long tenantId, long agreementId, long agreementItemId, long parkingResourceId,
      long vehicleId, Instant effectiveFrom, Instant effectiveTo, long operatorId) throws SQLException {
    Instant now = clock.instant();
    Instant effFrom = effectiveFrom != null ? effectiveFrom : now;
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AgreementMapper.class).insertParkingVehicleBinding(
          id, tenantId, agreementId, agreementItemId, parkingResourceId, vehicleId,
          toUtc(effFrom), effectiveTo == null ? null : toUtc(effectiveTo), operatorId, toUtc(now));
    }
    return new ParkingVehicleBindingView(
        id, tenantId, agreementId, agreementItemId, parkingResourceId, vehicleId,
        effFrom, effectiveTo, "ACTIVE", 0);
  }

  private static AgreementPartyView mapParty(Map<String, Object> r) {
    return new AgreementPartyView(
        toLong(col(r, "id")), toLong(col(r, "tenant_id")), toLong(col(r, "agreement_id")),
        toStr(col(r, "party_role")), toStr(col(r, "party_type")),
        toLongObj(col(r, "customer_id")), toLongObj(col(r, "organization_id")),
        toStr(col(r, "legal_name_snapshot")), toStr(col(r, "tax_no_snapshot")),
        toStr(col(r, "contact_name_snapshot")), toStr(col(r, "email_masked_snapshot")),
        toInstant(col(r, "effective_from")), toInstant(col(r, "effective_to")),
        toStr(col(r, "status")), toInt(col(r, "version")));
  }

  private static ResourceTransferView mapTransfer(Map<String, Object> r) {
    return new ResourceTransferView(
        toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "transfer_no")),
        toLong(col(r, "agreement_id")), toLong(col(r, "customer_id")),
        toLong(col(r, "from_resource_unit_id")), toLong(col(r, "to_resource_unit_id")),
        toInstant(col(r, "requested_effective_at")),
        toStr(col(r, "reason_type")), toStr(col(r, "reason")),
        toStr(col(r, "status")), toInt(col(r, "version")));
  }

  private static String maskEmail(String email) {
    if (email == null || !email.contains("@")) return email;
    int idx = email.indexOf('@');
    if (idx <= 2) return "***" + email.substring(idx);
    return email.substring(0, 2) + "***" + email.substring(idx);
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static Long toLongObj(Object val) {
    if (val == null) return null;
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static Instant toInstant(Object val) {
    if (val == null) return null;
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    return Instant.parse(String.valueOf(val));
  }
}
