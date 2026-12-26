package cc.ivera.alop.asset.application.service;

import cc.ivera.alop.asset.infrastructure.persistence.entity.AssetCertificateEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.AssetOwnershipUnitEntity;
import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetGovernanceMapper;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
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
      List<AssetOwnershipUnitEntity> existing = mapper.listOwnershipUnits(tenantId, cmd.assetId(), cmd.resourceUnitId());
      BigDecimal usedRatio = BigDecimal.ZERO;
      for (AssetOwnershipUnitEntity row : existing) {
        if (Objects.equals(row.getResourceUnitId(), cmd.resourceUnitId())
            && row.getOwnershipRatio() != null) {
          usedRatio = usedRatio.add(row.getOwnershipRatio());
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

  private static Map<String, Object> toCertView(AssetCertificateEntity r) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", r.getId());
    m.put("assetId", r.getAssetId());
    m.put("resourceUnitId", r.getResourceUnitId());
    m.put("certType", r.getCertType());
    m.put("certNo", r.getCertNo());
    m.put("ownerUnitName", r.getOwnerUnitName());
    m.put("issuingAuthority", r.getIssuingAuthority());
    m.put("certArea", r.getCertArea());
    m.put("usageType", r.getUsageType());
    m.put("issuedDate", r.getIssuedDate());
    m.put("expireDate", r.getExpireDate());
    m.put("encumbranceStatus", r.getEncumbranceStatus());
    m.put("status", r.getStatus());
    m.put("fileId", r.getFileId());
    m.put("remark", r.getRemark());
    m.put("version", r.getVersion());
    return m;
  }

  private static Map<String, Object> toOwnerView(AssetOwnershipUnitEntity r) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", r.getId());
    m.put("assetId", r.getAssetId());
    m.put("resourceUnitId", r.getResourceUnitId());
    m.put("ownerRefType", r.getOwnerRefType());
    m.put("ownerRefId", r.getOwnerRefId());
    m.put("ownerUnitName", r.getOwnerUnitName());
    m.put("ownerCreditCode", r.getOwnerCreditCode());
    m.put("ownershipRatio", r.getOwnershipRatio());
    m.put("isPrimary", r.getIsPrimary() != null && r.getIsPrimary() == 1);
    m.put("effectiveFrom", r.getEffectiveFrom());
    m.put("effectiveTo", r.getEffectiveTo());
    m.put("status", r.getStatus());
    m.put("version", r.getVersion());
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
}
