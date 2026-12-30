package cc.ivera.alop.ownersettlement.infrastructure.persistence.repository;

import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.STATEMENT_MARKER_SOURCE_TYPE;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asMoney;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.read;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.readJson;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toDateTime;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toInstant;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toJson;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.unwrapJsonText;
import static cc.ivera.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.write;

import cc.ivera.alop.ownersettlement.infrastructure.persistence.entity.OwnerSettlementBatchRowEntity;

import cc.ivera.alop.ownersettlement.api.enums.OwnerPayableStatus;
import cc.ivera.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import cc.ivera.alop.ownersettlement.domain.model.OwnerPayableLink;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import cc.ivera.alop.ownersettlement.domain.repository.OwnerStatementRepository;
import cc.ivera.alop.ownersettlement.domain.statement.OwnerStatement;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus + XML implementation of {@link OwnerStatementRepository}.
 *
 * <p>Persists statements strictly within the frozen V7.0 Flyway schema using
 * {@code owner_settlement_batch} plus an {@code OWNER_STATEMENT} marker item in
 * {@code owner_settlement_item}, enforcing tenant isolation and optimistic CAS.
 */
public class MyBatisOwnerStatementRepository implements OwnerStatementRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisOwnerStatementRepository(DataSource dataSource) {
    this(OwnerSettlementPersistenceSupport.buildFactory(dataSource));
  }

  public MyBatisOwnerStatementRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public OwnerStatement save(OwnerStatement statement) {
    Objects.requireNonNull(statement, "statement must not be null");
    write(sqlSessionFactory, mapper -> {
      OwnerSettlementBatchRowEntity existing = mapper.findStatementById(statement.tenantId(), statement.id());
      String metaJson = encodeMetadata(statement);
      if (existing == null) {
        mapper.insertBatch(
            statement.id(),
            statement.tenantId(),
            statement.statementNo(),
            statement.ownerId(),
            statement.periodStart(),
            statement.periodEnd(),
            statement.totalGrossAmount().value(),
            statement.totalDeductionAmount().value(),
            statement.totalPayableAmount().value(),
            statement.currency(),
            statement.status().name(),
            statement.version(),
            toDateTime(statement.createdAt()),
            toDateTime(statement.updatedAt()));
        mapper.insertBatchItem(
            statement.id(),
            statement.tenantId(),
            statement.id(),
            STATEMENT_MARKER_SOURCE_TYPE,
            statement.id(),
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            metaJson);
        return null;
      }

      int existingVersion = existing.getVersion() == null ? 0 : existing.getVersion();
      int updated;
      int expectedVersion;
      boolean timestampBump = false;
      if (statement.version() == existingVersion
          && existing.getStatus().equals(statement.status().name())) {
        expectedVersion = existingVersion;
        updated = mapper.updateStatementTimestampCas(
            statement.tenantId(),
            statement.id(),
            expectedVersion,
            toDateTime(statement.updatedAt()));
        timestampBump = true;
      } else {
        expectedVersion = statement.version() - 1;
        updated = mapper.updateStatementCas(
            statement.tenantId(),
            statement.id(),
            statement.status().name(),
            expectedVersion,
            toDateTime(statement.updatedAt()));
      }
      if (updated != 1) {
        throw new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_OPTIMISTIC_LOCK_CONFLICT,
            true,
            "Optimistic lock conflict updating owner_statement id=" + statement.id()
                + ", expectedVersion=" + expectedVersion);
      }
      if (timestampBump) {
        statement.recordVersionIncrement();
      }
      mapper.updateBatchItemTrace(
          statement.tenantId(),
          statement.id(),
          STATEMENT_MARKER_SOURCE_TYPE,
          statement.id(),
          metaJson);
      return null;
    });
    return statement;
  }

  @Override
  public Optional<OwnerStatement> findById(long tenantId, long statementId) {
    return read(sqlSessionFactory, mapper ->
        Optional.ofNullable(mapper.findStatementById(tenantId, statementId))
            .map(MyBatisOwnerStatementRepository::toDomain));
  }

  @Override
  public List<OwnerStatement> findByOwner(long tenantId, long ownerId) {
    return read(sqlSessionFactory, mapper ->
        mapper.findStatementsByOwner(tenantId, ownerId).stream()
            .map(MyBatisOwnerStatementRepository::toDomain)
            .toList());
  }

  private static String encodeMetadata(OwnerStatement statement) {
    Map<String, Object> meta = new LinkedHashMap<>();
    meta.put("batchIds", statement.batchIds());
    meta.put("decisionReason", statement.decisionReason());
    OwnerPayableLink link = statement.payableLink();
    if (link != null) {
      Map<String, Object> linkMap = new LinkedHashMap<>();
      linkMap.put("statementId", link.statementId());
      linkMap.put("sourceType", link.sourceType());
      linkMap.put("sourceId", link.sourceId());
      linkMap.put("apPayableId", link.apPayableId());
      linkMap.put("status", link.status().name());
      linkMap.put("confirmedAt", link.confirmedAt() == null ? null : link.confirmedAt().toString());
      meta.put("payableLink", linkMap);
    }
    return toJson(meta);
  }

  private static OwnerStatement toDomain(OwnerSettlementBatchRowEntity row) {
    JsonNode meta = readJson(unwrapJsonText(row.getStatementMetaJson()));
    List<Long> batchIds = new ArrayList<>();
    JsonNode batchIdNodes = meta.get("batchIds");
    if (batchIdNodes != null && batchIdNodes.isArray()) {
      for (JsonNode n : batchIdNodes) {
        batchIds.add(n.asLong());
      }
    }
    String decisionReason = meta.hasNonNull("decisionReason") ? meta.get("decisionReason").asText() : null;
    OwnerPayableLink payableLink = null;
    JsonNode linkNode = meta.get("payableLink");
    if (linkNode != null && !linkNode.isNull()) {
      Long apPayableId = linkNode.hasNonNull("apPayableId") ? linkNode.get("apPayableId").asLong() : null;
      Instant confirmedAt = linkNode.hasNonNull("confirmedAt")
          ? Instant.parse(linkNode.get("confirmedAt").asText()) : null;
      payableLink = new OwnerPayableLink(
          linkNode.get("statementId").asLong(),
          linkNode.get("sourceType").asText(),
          linkNode.get("sourceId").asText(),
          apPayableId,
          OwnerPayableStatus.valueOf(linkNode.get("status").asText()),
          confirmedAt);
    }
    return new OwnerStatement(
        row.getId(),
        row.getTenantId(),
        row.getBatchNo(),
        row.getOwnerId(),
        row.getPeriodStart(),
        row.getPeriodEnd(),
        asMoney(row.getGrossEligibleAmount()),
        asMoney(row.getDeductionAmount()),
        asMoney(row.getPayableAmount()),
        row.getCurrency(),
        batchIds,
        OwnerSettlementStatus.valueOf(row.getStatus()),
        payableLink,
        decisionReason,
        row.getVersion() == null ? 0 : row.getVersion(),
        toInstant(row.getCreatedAt()),
        toInstant(row.getUpdatedAt()));
  }
}
