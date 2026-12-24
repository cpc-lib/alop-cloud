package com.company.alop.ownersettlement.infrastructure.persistence.repository;

import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.BATCH_META_SOURCE_TYPE;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asInstant;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asInt;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asJsonText;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asLocalDate;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asLong;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asMoney;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.asString;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.read;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.readJson;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toDateTime;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toJson;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.toNumericSourceId;
import static com.company.alop.ownersettlement.infrastructure.persistence.repository.OwnerSettlementPersistenceSupport.write;

import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.api.enums.SettlementBatchType;
import com.company.alop.ownersettlement.api.enums.SettlementLineCategory;
import com.company.alop.ownersettlement.api.enums.SettlementSourceType;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import com.company.alop.ownersettlement.domain.repository.OwnerSettlementBatchRepository;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementBatch;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import com.company.alop.ownersettlement.infrastructure.persistence.mapper.OwnerSettlementDomainMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus + XML implementation of {@link OwnerSettlementBatchRepository}.
 *
 * <p>Enforces tenant isolation, optimistic CAS, and closed-batch immutability (INV-OS-4).
 */
public class MyBatisOwnerSettlementBatchRepository implements OwnerSettlementBatchRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisOwnerSettlementBatchRepository(DataSource dataSource) {
    this(OwnerSettlementPersistenceSupport.buildFactory(dataSource));
  }

  public MyBatisOwnerSettlementBatchRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public OwnerSettlementBatch save(OwnerSettlementBatch batch) {
    Objects.requireNonNull(batch, "batch must not be null");
    write(sqlSessionFactory, mapper -> {
      Map<String, Object> existing = mapper.findBatchById(batch.tenantId(), batch.id());
      if (existing == null) {
        mapper.insertBatch(
            batch.id(),
            batch.tenantId(),
            batch.batchNo(),
            batch.ownerId(),
            batch.periodStart(),
            batch.periodEnd(),
            batch.grossEligibleAmount().value(),
            batch.deductionAmount().value(),
            batch.payableAmount().value(),
            batch.currency(),
            batch.status().name(),
            batch.version(),
            toDateTime(batch.createdAt()),
            toDateTime(batch.updatedAt()));
        insertItemsOrMeta(mapper, batch);
        return null;
      }

      OwnerSettlementStatus existingStatus = OwnerSettlementStatus.valueOf(asString(existing, "status"));
      if (existingStatus.isImmutableBatchState()) {
        throw new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_BATCH_IMMUTABLE,
            false,
            "Batch " + batch.batchNo() + " in status " + existingStatus + " is immutable; use an adjustment batch");
      }

      int expectedVersion = batch.version() - 1;
      int updated = mapper.updateBatchCas(
          batch.tenantId(),
          batch.id(),
          batch.grossEligibleAmount().value(),
          batch.deductionAmount().value(),
          batch.payableAmount().value(),
          batch.status().name(),
          expectedVersion,
          toDateTime(batch.updatedAt()));
      if (updated != 1) {
        throw new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_OPTIMISTIC_LOCK_CONFLICT,
            true,
            "Optimistic lock conflict updating owner_settlement_batch id=" + batch.id()
                + ", expectedVersion=" + expectedVersion);
      }
      mapper.deleteBatchItems(batch.tenantId(), batch.id());
      insertItemsOrMeta(mapper, batch);
      return null;
    });
    return batch;
  }

  @Override
  public Optional<OwnerSettlementBatch> findById(long tenantId, long batchId) {
    return read(sqlSessionFactory, mapper ->
        Optional.ofNullable(mapper.findBatchById(tenantId, batchId))
            .map(row -> toDomain(mapper, tenantId, row)));
  }

  @Override
  public Optional<OwnerSettlementBatch> findByBatchNo(long tenantId, String batchNo) {
    return read(sqlSessionFactory, mapper ->
        Optional.ofNullable(mapper.findBatchByBatchNo(tenantId, batchNo))
            .map(row -> toDomain(mapper, tenantId, row)));
  }

  @Override
  public List<OwnerSettlementBatch> findByTenant(long tenantId, Long ownerId, OwnerSettlementStatus status) {
    String statusName = status == null ? null : status.name();
    return read(sqlSessionFactory, mapper ->
        mapper.findBatchesByTenant(tenantId, ownerId, statusName).stream()
            .map(row -> toDomain(mapper, tenantId, row))
            .toList());
  }

  private static void insertItemsOrMeta(OwnerSettlementDomainMapper mapper, OwnerSettlementBatch batch) {
    if (batch.items().isEmpty()) {
      if (batch.batchType() != SettlementBatchType.REGULAR || batch.originalBatchId() != null) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("batchType", batch.batchType().name());
        meta.put("originalBatchId", batch.originalBatchId());
        mapper.insertBatchItem(
            batch.id(),
            batch.tenantId(),
            batch.id(),
            BATCH_META_SOURCE_TYPE,
            batch.id(),
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            toJson(meta));
      }
      return;
    }
    for (OwnerSettlementItem item : batch.items()) {
      mapper.insertBatchItem(
          item.id(),
          item.tenantId(),
          item.batchId(),
          item.source().sourceType().name(),
          toNumericSourceId(item.source()),
          item.grossAmount().value(),
          item.deductionAmount().value(),
          item.settlementAmount().value(),
          encodeItemTrace(batch, item));
    }
  }

  private static OwnerSettlementBatch toDomain(
      OwnerSettlementDomainMapper mapper, long tenantId, Map<String, Object> row) {
    long batchId = asLong(row, "id");
    List<Map<String, Object>> itemRows = mapper.findItemsByBatchId(tenantId, batchId);

    SettlementBatchType batchType = SettlementBatchType.REGULAR;
    Long originalBatchId = null;
    List<OwnerSettlementItem> items = new ArrayList<>();

    for (Map<String, Object> itemRow : itemRows) {
      String sourceTypeStr = asString(itemRow, "source_type");
      JsonNode traceJson = readJson(asJsonText(itemRow, "calculation_trace_json"));
      if (traceJson.hasNonNull("batchType")) {
        batchType = SettlementBatchType.valueOf(traceJson.get("batchType").asText());
      }
      if (traceJson.hasNonNull("originalBatchId")) {
        originalBatchId = traceJson.get("originalBatchId").asLong();
      }
      if (BATCH_META_SOURCE_TYPE.equals(sourceTypeStr)) {
        continue;
      }
      String sourceIdStr = traceJson.hasNonNull("sourceId")
          ? traceJson.get("sourceId").asText()
          : Long.toString(asLong(itemRow, "source_id"));
      SettlementLineCategory category = traceJson.hasNonNull("category")
          ? SettlementLineCategory.valueOf(traceJson.get("category").asText())
          : SettlementLineCategory.REVENUE;
      String originalTrace = traceJson.hasNonNull("trace")
          ? traceJson.get("trace").asText()
          : traceJson.toString();

      items.add(new OwnerSettlementItem(
          asLong(itemRow, "id"),
          asLong(itemRow, "tenant_id"),
          asLong(itemRow, "batch_id"),
          SourceReference.of(SettlementSourceType.valueOf(sourceTypeStr), sourceIdStr),
          category,
          asMoney(itemRow, "gross_amount"),
          asMoney(itemRow, "deduction_amount"),
          asMoney(itemRow, "settlement_amount"),
          originalTrace));
    }

    return new OwnerSettlementBatch(
        batchId,
        asLong(row, "tenant_id"),
        asString(row, "batch_no"),
        asLong(row, "owner_id"),
        batchType,
        originalBatchId,
        asLocalDate(row, "period_start"),
        asLocalDate(row, "period_end"),
        asMoney(row, "gross_eligible_amount"),
        asMoney(row, "deduction_amount"),
        asMoney(row, "payable_amount"),
        asString(row, "currency"),
        OwnerSettlementStatus.valueOf(asString(row, "status")),
        asInt(row, "version"),
        asInstant(row, "created_at"),
        asInstant(row, "updated_at"),
        items);
  }

  private static String encodeItemTrace(OwnerSettlementBatch batch, OwnerSettlementItem item) {
    Map<String, Object> envelope = new LinkedHashMap<>();
    envelope.put("sourceId", item.source().sourceId());
    envelope.put("category", item.category().name());
    envelope.put("trace", item.calculationTraceJson());
    envelope.put("batchType", batch.batchType().name());
    envelope.put("originalBatchId", batch.originalBatchId());
    return toJson(envelope);
  }
}
