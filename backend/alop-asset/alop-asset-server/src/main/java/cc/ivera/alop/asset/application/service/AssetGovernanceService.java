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

  public record CertificateView(
      long id, long assetId, Long resourceUnitId, String certType, String certNo,
      String ownerUnitName, String issuingAuthority, BigDecimal certArea, String usageType,
      LocalDate issuedDate, LocalDate expireDate, String encumbranceStatus, String status,
      Long fileId, String remark, int version) {}

  public record OwnershipUnitView(
      long id, long assetId, Long resourceUnitId, String ownerRefType, Long ownerRefId,
      String ownerUnitName, String ownerCreditCode, BigDecimal ownershipRatio, boolean isPrimary,
      LocalDate effectiveFrom, LocalDate effectiveTo, String status, int version) {}

  public CertificateView addCertificate(long tenantId, CreateCertificateCmd cmd) {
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
    return new CertificateView(
        id, cmd.assetId(), cmd.resourceUnitId(), type, cmd.certNo().trim(),
        trimOrNull(cmd.ownerUnitName()), trimOrNull(cmd.issuingAuthority()),
        cmd.certArea(), trimOrNull(cmd.usageType()),
        cmd.issuedDate(), cmd.expireDate(), enc, "ACTIVE",
        cmd.fileId(), trimOrNull(cmd.remark()), 0);
  }

  public List<CertificateView> listCertificates(long tenantId, long assetId, Long resourceUnitId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetGovernanceMapper.class)
          .listCertificates(tenantId, assetId, resourceUnitId)
          .stream().map(AssetGovernanceService::toCertView).toList();
    }
  }

  public List<CertificateView> listExpiringCertificates(long tenantId, int withinDays) {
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

  public OwnershipUnitView addOwnershipUnit(long tenantId, CreateOwnershipUnitCmd cmd) {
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

    Integer expectedAssetVer = readAssetVersionBestEffort(tenantId, cmd.assetId());
    LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        AssetGovernanceMapper mapper = session.getMapper(AssetGovernanceMapper.class);
        if (expectedAssetVer != null
            && mapper.bumpAssetVersionCas(tenantId, cmd.assetId(), expectedAssetVer, now) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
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
        mapper.insertOwnershipUnit(
            id, tenantId, cmd.assetId(), cmd.resourceUnitId(), refType, cmd.ownerRefId(),
            cmd.ownerUnitName().trim(), trimOrNull(cmd.ownerCreditCode()),
            ratio, cmd.primary() ? 1 : 0, effFrom, cmd.effectiveTo(), "ACTIVE", now);
        session.commit();
        committed = true;
        return new OwnershipUnitView(
            id, cmd.assetId(), cmd.resourceUnitId(), refType, cmd.ownerRefId(),
            cmd.ownerUnitName().trim(), trimOrNull(cmd.ownerCreditCode()),
            ratio, cmd.primary(), effFrom, cmd.effectiveTo(), "ACTIVE", 0);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  private Integer readAssetVersionBestEffort(long tenantId, long assetId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AssetGovernanceMapper.class).findAssetVersion(tenantId, assetId);
    } catch (RuntimeException ex) {
      return null;
    }
  }

  public List<OwnershipUnitView> listOwnershipUnits(long tenantId, long assetId, Long resourceUnitId) {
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

  private static CertificateView toCertView(AssetCertificateEntity r) {
    return new CertificateView(
        r.getId(),
        r.getAssetId(),
        r.getResourceUnitId(),
        r.getCertType(),
        r.getCertNo(),
        r.getOwnerUnitName(),
        r.getIssuingAuthority(),
        r.getCertArea(),
        r.getUsageType(),
        r.getIssuedDate(),
        r.getExpireDate(),
        r.getEncumbranceStatus(),
        r.getStatus(),
        r.getFileId(),
        r.getRemark(),
        r.getVersion() == null ? 0 : r.getVersion());
  }

  private static OwnershipUnitView toOwnerView(AssetOwnershipUnitEntity r) {
    return new OwnershipUnitView(
        r.getId(),
        r.getAssetId(),
        r.getResourceUnitId(),
        r.getOwnerRefType(),
        r.getOwnerRefId(),
        r.getOwnerUnitName(),
        r.getOwnerCreditCode(),
        r.getOwnershipRatio(),
        r.getIsPrimary() != null && r.getIsPrimary() == 1,
        r.getEffectiveFrom(),
        r.getEffectiveTo(),
        r.getStatus(),
        r.getVersion() == null ? 0 : r.getVersion());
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
