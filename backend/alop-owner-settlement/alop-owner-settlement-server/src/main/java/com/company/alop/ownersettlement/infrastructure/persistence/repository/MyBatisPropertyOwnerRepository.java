package com.company.alop.ownersettlement.infrastructure.persistence.repository;

import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asInstant;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asInt;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asLong;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asString;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.read;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toDateTime;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.write;

import com.company.alop.ownersettlement.api.enums.OwnerStatus;
import com.company.alop.ownersettlement.api.enums.OwnerType;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import com.company.alop.ownersettlement.domain.owner.PropertyOwner;
import com.company.alop.ownersettlement.domain.repository.PropertyOwnerRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML implementation of {@link PropertyOwnerRepository}. */
public class MyBatisPropertyOwnerRepository implements PropertyOwnerRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisPropertyOwnerRepository(DataSource dataSource) {
    this(OwnerSettlementPersistenceSupport.buildFactory(dataSource));
  }

  public MyBatisPropertyOwnerRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public PropertyOwner save(PropertyOwner owner) {
    Objects.requireNonNull(owner, "owner must not be null");
    write(sqlSessionFactory, mapper -> {
      Map<String, Object> existing = mapper.findPropertyOwnerById(owner.tenantId(), owner.id());
      if (existing == null) {
        mapper.insertPropertyOwner(
            owner.id(),
            owner.tenantId(),
            owner.ownerNo(),
            owner.ownerType().name(),
            owner.ownerName(),
            owner.taxNo(),
            owner.status().name(),
            owner.version(),
            toDateTime(owner.createdAt()),
            toDateTime(owner.updatedAt()));
        return null;
      }
      int expectedVersion = owner.version() - 1;
      int updated = mapper.updatePropertyOwnerCas(
          owner.tenantId(),
          owner.id(),
          owner.ownerName(),
          owner.taxNo(),
          owner.status().name(),
          expectedVersion,
          toDateTime(owner.updatedAt()));
      if (updated != 1) {
        throw new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_OPTIMISTIC_LOCK_CONFLICT,
            true,
            "Optimistic lock conflict updating property_owner id=" + owner.id()
                + ", expectedVersion=" + expectedVersion);
      }
      return null;
    });
    return owner;
  }

  @Override
  public Optional<PropertyOwner> findById(long tenantId, long ownerId) {
    return read(sqlSessionFactory, mapper ->
        Optional.ofNullable(mapper.findPropertyOwnerById(tenantId, ownerId))
            .map(MyBatisPropertyOwnerRepository::toDomain));
  }

  @Override
  public Optional<PropertyOwner> findByOwnerNo(long tenantId, String ownerNo) {
    return read(sqlSessionFactory, mapper ->
        Optional.ofNullable(mapper.findPropertyOwnerByOwnerNo(tenantId, ownerNo))
            .map(MyBatisPropertyOwnerRepository::toDomain));
  }

  @Override
  public List<PropertyOwner> findByTenant(long tenantId) {
    return read(sqlSessionFactory, mapper ->
        mapper.findPropertyOwnersByTenant(tenantId).stream()
            .map(MyBatisPropertyOwnerRepository::toDomain)
            .toList());
  }

  private static PropertyOwner toDomain(Map<String, Object> row) {
    return new PropertyOwner(
        asLong(row, "id"),
        asLong(row, "tenant_id"),
        asString(row, "owner_no"),
        OwnerType.valueOf(asString(row, "owner_type")),
        asString(row, "owner_name"),
        asString(row, "tax_no"),
        OwnerStatus.valueOf(asString(row, "status")),
        asInt(row, "version"),
        asInstant(row, "created_at"),
        asInstant(row, "updated_at"));
  }
}
