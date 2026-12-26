package cc.ivera.alop.ownersettlement.infrastructure.persistence.repository;

import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.read;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toDateTime;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toInstant;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toLocalDate;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toStartOfDay;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.write;

import cc.ivera.alop.ownersettlement.infrastructure.persistence.entity.OwnerOperatingAgreementRowEntity;

import cc.ivera.alop.ownersettlement.api.enums.AgreementStatus;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import cc.ivera.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import cc.ivera.alop.ownersettlement.domain.repository.OwnerOperatingAgreementRepository;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML implementation of {@link OwnerOperatingAgreementRepository}. */
public class MyBatisOwnerOperatingAgreementRepository implements OwnerOperatingAgreementRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisOwnerOperatingAgreementRepository(DataSource dataSource) {
    this(OwnerSettlementPersistenceSupport.buildFactory(dataSource));
  }

  public MyBatisOwnerOperatingAgreementRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public OwnerOperatingAgreement save(OwnerOperatingAgreement agreement) {
    Objects.requireNonNull(agreement, "agreement must not be null");
    write(sqlSessionFactory, mapper -> {
      OwnerOperatingAgreementRowEntity existing = mapper.findOperatingAgreementById(agreement.tenantId(), agreement.id());
      if (existing == null) {
        mapper.insertOperatingAgreement(
            agreement.id(),
            agreement.tenantId(),
            agreement.ownerId(),
            agreement.assetId(),
            agreement.agreementNo(),
            toStartOfDay(agreement.effectiveFrom()),
            toStartOfDay(agreement.effectiveTo()),
            agreement.status().name(),
            agreement.version(),
            toDateTime(agreement.createdAt()),
            toDateTime(agreement.updatedAt()));
        return null;
      }
      int expectedVersion = agreement.version() - 1;
      int updated = mapper.updateOperatingAgreementCas(
          agreement.tenantId(),
          agreement.id(),
          agreement.status().name(),
          expectedVersion,
          toDateTime(agreement.updatedAt()));
      if (updated != 1) {
        throw new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_OPTIMISTIC_LOCK_CONFLICT,
            true,
            "Optimistic lock conflict updating owner_operating_agreement id=" + agreement.id()
                + ", expectedVersion=" + expectedVersion);
      }
      return null;
    });
    return agreement;
  }

  @Override
  public Optional<OwnerOperatingAgreement> findById(long tenantId, long agreementId) {
    return read(sqlSessionFactory, mapper ->
        Optional.ofNullable(mapper.findOperatingAgreementById(tenantId, agreementId))
            .map(MyBatisOwnerOperatingAgreementRepository::toDomain));
  }

  @Override
  public List<OwnerOperatingAgreement> findByOwner(long tenantId, long ownerId) {
    return read(sqlSessionFactory, mapper ->
        mapper.findOperatingAgreementsByOwner(tenantId, ownerId).stream()
            .map(MyBatisOwnerOperatingAgreementRepository::toDomain)
            .toList());
  }

  @Override
  public List<OwnerOperatingAgreement> findByOwnerAndAsset(long tenantId, long ownerId, long assetId) {
    return read(sqlSessionFactory, mapper ->
        mapper.findOperatingAgreementsByOwnerAndAsset(tenantId, ownerId, assetId).stream()
            .map(MyBatisOwnerOperatingAgreementRepository::toDomain)
            .toList());
  }

  private static OwnerOperatingAgreement toDomain(OwnerOperatingAgreementRowEntity row) {
    return new OwnerOperatingAgreement(
        row.getId(),
        row.getTenantId(),
        row.getOwnerId(),
        row.getAssetId(),
        row.getAgreementNo(),
        toLocalDate(row.getEffectiveFrom()),
        toLocalDate(row.getEffectiveTo()),
        AgreementStatus.valueOf(row.getStatus()),
        row.getVersion() == null ? 0 : row.getVersion(),
        toInstant(row.getCreatedAt()),
        toInstant(row.getUpdatedAt()));
  }
}
