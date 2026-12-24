package com.company.alop.asset.application.service;

import com.company.alop.asset.infrastructure.persistence.mapper.AssetGovernanceMapper;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Application service for asset certificates ({@code asset_certificate}) and
 * ownership units ({@code asset_ownership_unit}) with optimistic locking and sealed-certificate guards.
 */
public class AssetGovernanceService {

  public static final Set<String> ALLOWED_CERT_TYPES = Set.of(
      "REAL_ESTATE", "LAND", "FIRE_SAFETY", "LEASE_FILING", "OTHER");
  public static final Set<String> ALLOWED_ENCUMBRANCES = Set.of("CLEAR", "MORTGAGED", "SEALED");
  public static final Set<String> ALLOWED_OWNER_REF_TYPES = Set.of(
      "ORG_UNIT", "PROPERTY_OWNER", "EXTERNAL_ENTITY");

  public static final ErrorDefinition INVALID_GOVERNANCE_INPUT =
      new ErrorDefinition("INVALID_GOVERNANCE_INPUT", 400, false, "Invalid certificate or ownership input");
  public static final ErrorDefinition OWNERSHIP_RATIO_EXCEEDED =
      new ErrorDefinition("OWNERSHIP_RATIO_EXCEEDED", 409, false, "Total active ownership ratio cannot exceed 100%");
  public static final ErrorDefinition ASSET_CERTIFICATE_SEALED =
      new ErrorDefinition("ASSET_CERTIFICATE_SEALED", 409, false, "Asset has an active SEALED certificate");

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(17);

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public AssetGovernanceService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public AssetGovernanceService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(AssetGovernanceMapper.class),
            List.of("mapper/AssetGovernanceMapper.xml")),
        idGenerator, clock);
  }

  public AssetGovernanceService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record CreateCertificateCmd(
      long assetId,
      Long resourceUnitId,
      String certType,
      String certNo,
      String ownerUnitName,
      String issuingAuthority,
      BigDecimal certArea,
      String usageType,
      LocalDate issuedDate,
      LocalDate expireDate,
      String encumbranceStatus,
      Long fileId,
      String remark) {}

  public record CreateOwnershipUnitCmd(
      long assetId,
      Long resourceUnitId,
      String ownerRefType,
      Long ownerRefId,
      String ownerUnitName,
      String ownerCreditCode,
      BigDecimal ownershipRatio,
      boolean primary,
      LocalDate effectiveFrom,
      LocalDate effectiveTo) {}

  public Map<String, Object> addCertificate(long tenantId, CreateCertificateCmd cmd) {
    if (tenantId <= 0 || cmd == null || cmd.assetId() <= 0
        || cmd.certNo() == null || cmd.certNo().isBlank()) {
      throw new BusinessException(INVALID_GOVERNANCE_INPUT);
    }
    String type = normalizeEnum(cmd.certType(), "REAL_ESTATE", ALLOWED_CERT_TYPES);
    String enc = normalizeEnum(cmd.encumbranceStatus(), "CLEAR", ALLOWED_ENCUMBRANCES);
    if (cmd.issuedDate() != null && cmd.expireDate() != null && cmd.expireDate().isBefore(cmd.issuedDate())) {
      throw new BusinessException(INVALID_GOVERNANCE_INPUT);
    }
    long id = idGenerator.getAsLong();
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(AssetGovernanceMapper.class).insertCertificate(
          id, tenantId, cmd.assetId(), cmd.resourceUnitId(), type, cmd.certNo().trim(),
          trimOrNull(cmd.ownerUnitName()), trimOrNull(cmd.issuingAuthority()),
          cmd.certArea(), trimOrNull(cmd.usageType()),
          cmd.issuedDate(), cmd.expireDate(), enc, "ACTIVE",
          cmd.fileId(), trimOrNull(cmd.remark()), now);
    }
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("id", id);
    result.put("assetId", cmd.assetId());
    result.put("resourceUnitId", cmd.resourceUnitId());
    result.put("certType", type);
    result.put("certNo", cmd.certNo().trim());
    result.put("encumbranceStatus", enc);
    result.put("status", "ACTIVE");
    result.put("version", 0);
    return result;
  }

  public List<Map<String, Object>> listCertificates(long tenantId, long assetId, Long resourceUnitId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetGovernanceMapper.class)
          .listCertificates(tenantId, assetId, resourceUnitId)
          .stream().map(AssetGovernanceService::toCertView).toList();
    }
  }

  public List<Map<String, Object>> listExpiringCertificates(long tenantId, int withinDays) {
    int safeDays = Math.max(1, Math.min(365, withinDays));
    LocalDate deadline = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC).plusDays(safeDays);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetGovernanceMapper.class)
          .listExpiringCertificates(tenantId, deadline)
          .stream().map(AssetGovernanceService::toCertView).toList();
    }
  }

  public void updateCertificateEncumbrance(
      long tenantId, long certId, String encumbranceStatus, int expectedVersion) {
    String enc = normalizeEnum(encumbranceStatus, null, ALLOWED_ENCUMBRANCES);
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      int updated = session.getMapper(AssetGovernanceMapper.class)
          .updateCertificateEncumbrance(tenantId, certId, enc, expectedVersion, now);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  public void archiveCertificate(long tenantId, long certId, int expectedVersion) {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      int updated = session.getMapper(AssetGovernanceMapper.class)
          .archiveCertificate(tenantId, certId, expectedVersion, now);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  public boolean hasSealedCertificate(long tenantId, long assetId, Long resourceUnitId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetGovernanceMapper.class)
          .countSealedCertificates(tenantId, assetId, resourceUnitId) > 0;
    }
  }

  public void assertNotSealed(long tenantId, long assetId, Long resourceUnitId) {
    if (hasSealedCertificate(tenantId, assetId, resourceUnitId)) {
      throw new BusinessException(ASSET_CERTIFICATE_SEALED);
    }
  }

  public Map<String, Object> addOwnershipUnit(long tenantId, CreateOwnershipUnitCmd cmd) {
    if (tenantId <= 0 || cmd == null || cmd.assetId() <= 0
        || cmd.ownerUnitName() == null || cmd.ownerUnitName().isBlank()) {
      throw new BusinessException(INVALID_GOVERNANCE_INPUT);
    }
    String refType = normalizeEnum(cmd.ownerRefType(), "ORG_UNIT", ALLOWED_OWNER_REF_TYPES);
    BigDecimal ratio = cmd.ownershipRatio() == null ? new BigDecimal("100.00") : cmd.ownershipRatio();
    if (ratio.compareTo(BigDecimal.ZERO) <= 0 || ratio.compareTo(new BigDecimal("100.00")) > 0) {
      throw new BusinessException(INVALID_GOVERNANCE_INPUT);
    }
    LocalDate effFrom = cmd.effectiveFrom() == null
        ? LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC) : cmd.effectiveFrom();
    if (cmd.effectiveTo() != null && cmd.effectiveTo().isBefore(effFrom)) {
      throw new BusinessException(INVALID_GOVERNANCE_INPUT);
    }

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AssetGovernanceMapper mapper = session.getMapper(AssetGovernanceMapper.class);
      List<Map<String, Object>> existing = mapper.listOwnershipUnits(tenantId, cmd.assetId(), cmd.resourceUnitId());
      BigDecimal usedRatio = BigDecimal.ZERO;
      for (Map<String, Object> row : existing) {
        Object existingUnit = col(row, "resource_unit_id");
        boolean sameScope = Objects.equals(
            existingUnit == null ? null : ((Number) existingUnit).longValue(), cmd.resourceUnitId());
        if (sameScope) {
          Object r = col(row, "ownership_ratio");
          if (r != null) {
            usedRatio = usedRatio.add(new BigDecimal(r.toString()));
          }
        }
      }
      if (usedRatio.add(ratio).compareTo(new BigDecimal("100.00")) > 0) {
        throw new BusinessException(OWNERSHIP_RATIO_EXCEEDED);
      }
      long id = idGenerator.getAsLong();
      LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
      mapper.insertOwnershipUnit(
          id, tenantId, cmd.assetId(), cmd.resourceUnitId(), refType, cmd.ownerRefId(),
          cmd.ownerUnitName().trim(), trimOrNull(cmd.ownerCreditCode()),
          ratio, cmd.primary() ? 1 : 0, effFrom, cmd.effectiveTo(), "ACTIVE", now);

      Map<String, Object> result = new LinkedHashMap<>();
      result.put("id", id);
      result.put("assetId", cmd.assetId());
      result.put("resourceUnitId", cmd.resourceUnitId());
      result.put("ownerRefType", refType);
      result.put("ownerUnitName", cmd.ownerUnitName().trim());
      result.put("ownershipRatio", ratio);
      result.put("isPrimary", cmd.primary());
      result.put("status", "ACTIVE");
      result.put("version", 0);
      return result;
    }
  }

  public List<Map<String, Object>> listOwnershipUnits(long tenantId, long assetId, Long resourceUnitId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetGovernanceMapper.class)
          .listOwnershipUnits(tenantId, assetId, resourceUnitId)
          .stream().map(AssetGovernanceService::toOwnerView).toList();
    }
  }

  public void deactivateOwnershipUnit(long tenantId, long ownershipId, int expectedVersion) {
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      int updated = session.getMapper(AssetGovernanceMapper.class)
          .deactivateOwnershipUnit(tenantId, ownershipId, expectedVersion, now);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  private static Map<String, Object> toCertView(Map<String, Object> r) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", col(r, "id"));
    m.put("assetId", col(r, "asset_id"));
    m.put("resourceUnitId", col(r, "resource_unit_id"));
    m.put("certType", col(r, "cert_type"));
    m.put("certNo", col(r, "cert_no"));
    m.put("ownerUnitName", col(r, "owner_unit_name"));
    m.put("issuingAuthority", col(r, "issuing_authority"));
    m.put("certArea", col(r, "cert_area"));
    m.put("usageType", col(r, "usage_type"));
    m.put("issuedDate", col(r, "issued_date"));
    m.put("expireDate", col(r, "expire_date"));
    m.put("encumbranceStatus", col(r, "encumbrance_status"));
    m.put("status", col(r, "status"));
    m.put("fileId", col(r, "file_id"));
    m.put("remark", col(r, "remark"));
    m.put("version", col(r, "version"));
    return m;
  }

  private static Map<String, Object> toOwnerView(Map<String, Object> r) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", col(r, "id"));
    m.put("assetId", col(r, "asset_id"));
    m.put("resourceUnitId", col(r, "resource_unit_id"));
    m.put("ownerRefType", col(r, "owner_ref_type"));
    m.put("ownerRefId", col(r, "owner_ref_id"));
    m.put("ownerUnitName", col(r, "owner_unit_name"));
    m.put("ownerCreditCode", col(r, "owner_credit_code"));
    m.put("ownershipRatio", col(r, "ownership_ratio"));
    Object p = col(r, "is_primary");
    m.put("isPrimary", p instanceof Number n ? n.intValue() == 1 : Boolean.parseBoolean(String.valueOf(p)));
    m.put("effectiveFrom", col(r, "effective_from"));
    m.put("effectiveTo", col(r, "effective_to"));
    m.put("status", col(r, "status"));
    m.put("version", col(r, "version"));
    return m;
  }

  private static String normalizeEnum(String raw, String fallback, Set<String> allowed) {
    String val = (raw == null || raw.isBlank()) ? fallback : raw.trim().toUpperCase(Locale.ROOT);
    if (val == null || !allowed.contains(val)) {
      throw new BusinessException(INVALID_GOVERNANCE_INPUT);
    }
    return val;
  }

  private static String trimOrNull(String raw) {
    if (raw == null) return null;
    String t = raw.trim();
    return t.isEmpty() ? null : t;
  }

  private static Object col(Map<String, Object> row, String key) {
    if (row.containsKey(key)) return row.get(key);
    String upper = key.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return null;
  }
}
