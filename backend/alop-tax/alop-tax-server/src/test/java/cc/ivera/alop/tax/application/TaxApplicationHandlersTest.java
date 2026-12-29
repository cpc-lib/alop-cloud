package cc.ivera.alop.tax.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.tax.api.dto.TaxCategoryDto;
import cc.ivera.alop.tax.api.dto.TaxRuleDto;
import cc.ivera.alop.tax.api.dto.TaxSnapshotDto;
import cc.ivera.alop.tax.api.enums.AmountMode;
import cc.ivera.alop.tax.api.enums.TaxMode;
import cc.ivera.alop.tax.api.enums.TaxRuleStatus;
import cc.ivera.alop.tax.application.assembler.TaxDtoAssembler;
import cc.ivera.alop.tax.application.command.TaxCommandHandler;
import cc.ivera.alop.tax.application.command.TaxCommands;
import cc.ivera.alop.tax.application.query.TaxQueries;
import cc.ivera.alop.tax.application.query.TaxQueryHandler;
import cc.ivera.alop.tax.application.saga.TaxRulePublicationSaga;
import cc.ivera.alop.tax.domain.event.TaxDomainEvent;
import cc.ivera.alop.tax.domain.event.TaxRulePublishedDomainEvent;
import cc.ivera.alop.tax.domain.model.TaxErrors;
import cc.ivera.alop.tax.domain.repository.TaxCategoryRepository;
import cc.ivera.alop.tax.domain.repository.TaxRuleRepository;
import cc.ivera.alop.tax.domain.service.TaxCalculator;
import cc.ivera.alop.tax.domain.specification.TaxRuleResolutionSpecification;
import cc.ivera.alop.tax.domain.taxcategory.TaxCategory;
import cc.ivera.alop.tax.domain.taxrule.TaxRule;
import cc.ivera.alop.tax.domain.taxsnapshot.TaxSnapshot;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class TaxApplicationHandlersTest {

  private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");
  private static final Instant T1 = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant T2 = Instant.parse("2026-07-01T00:00:00Z");

  @Test
  void commandAndQueryHandlersEnforceScopeOverlapVersionAndPublishEvents() throws Exception {
    InMemoryRuleRepo ruleRepo = new InMemoryRuleRepo();
    InMemoryCategoryRepo categoryRepo = new InMemoryCategoryRepo();
    List<TaxDomainEvent> events = new ArrayList<>();
    AtomicLong ids = new AtomicLong(1L);
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:tax_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (InputStream in = getClass().getResourceAsStream("/db/extensions/V101__durable_saga_tables.sql");
         Connection conn = ds.getConnection();
         Statement st = conn.createStatement()) {
      for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    JdbcSagaStore sagaStore = new JdbcSagaStore(ids::incrementAndGet, clock);
    DurableSagaExecutor sagaExecutor =
        new DurableSagaExecutor(sagaStore, SagaRetryPolicy.defaults(), SagaAlertSink.noop(), clock);

    TaxCommandHandler commands = new TaxCommandHandler(ruleRepo, categoryRepo, events::add, ids::getAndIncrement, clock);
    TaxQueryHandler queries = new TaxQueryHandler(ruleRepo, categoryRepo);
    TaxRulePublicationSaga saga = new TaxRulePublicationSaga(commands, ds, sagaStore, sagaExecutor);

    // Tenant cannot create platform category
    assertThrows(BusinessException.class, () -> commands.handle(
        new TaxCommands.CreateTaxCategoryCommand(10L, false, "RENT", "Rent")));

    TaxCategoryDto category = commands.handle(
        new TaxCommands.CreateTaxCategoryCommand(0L, true, "RENT", "Rent"));
    assertTrue(category.isPlatformScope());

    // Create & publish platform fallback rule
    TaxRuleDto platformDraft = commands.handle(new TaxCommands.CreateTaxRuleCommand(
        0L, true, 0L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE, new BigDecimal("0.09"), T1, null));
    TaxRuleDto platformActive = commands.handle(new TaxCommands.PublishTaxRuleCommand(
        0L, true, 0L, platformDraft.id(), platformDraft.versionNo(), "initial"));
    assertEquals(TaxRuleStatus.ACTIVE, platformActive.status());
    assertTrue(events.stream().anyMatch(e -> e instanceof TaxRulePublishedDomainEvent));

    // Create & publish tenant override rule
    TaxRuleDto tenantDraft = commands.handle(new TaxCommands.CreateTaxRuleCommand(
        10L, false, 10L, "CN", "RENT", TaxMode.TAX_INCLUSIVE, new BigDecimal("0.13"), T1, T2));

    // Stale version fails with TAX_RULE_VERSION_CONFLICT
    BusinessException versionEx = assertThrows(BusinessException.class, () -> commands.handle(
        new TaxCommands.PublishTaxRuleCommand(10L, false, 10L, tenantDraft.id(), 99, "stale")));
    assertEquals(TaxErrors.VERSION_CONFLICT.code(), versionEx.error().code());

    TaxRuleDto tenantActive = commands.handle(new TaxCommands.PublishTaxRuleCommand(
        10L, false, 10L, tenantDraft.id(), tenantDraft.versionNo(), "tenant override"));

    // Overlapping tenant rule rejected
    BusinessException overlapEx = assertThrows(BusinessException.class, () -> commands.handle(
        new TaxCommands.CreateTaxRuleCommand(
            10L, false, 10L, "CN", "RENT", TaxMode.TAX_INCLUSIVE, new BigDecimal("0.06"), T1, null)));
    assertEquals(TaxErrors.INTERVAL_OVERLAP.code(), overlapEx.error().code());

    // Calculation uses tenant override (113.00 gross at 13% -> 100.00 net + 13.00 tax)
    var tenantCalc = queries.handle(new TaxQueries.CalculateTaxQuery(
        10L, "CN", "RENT", Instant.parse("2026-03-01T00:00:00Z"),
        new BigDecimal("113.00"), "CNY", AmountMode.GROSS));
    assertEquals(tenantActive.id(), tenantCalc.ruleId());
    assertEquals(new BigDecimal("100.00"), tenantCalc.netAmount());
    assertEquals(new BigDecimal("13.00"), tenantCalc.taxAmount());

    // Tenant 20 falls back to platform 9% rule
    var fallbackCalc = queries.handle(new TaxQueries.CalculateTaxQuery(
        20L, "CN", "RENT", Instant.parse("2026-03-01T00:00:00Z"),
        new BigDecimal("100.00"), "CNY", AmountMode.NET));
    assertEquals(platformActive.id(), fallbackCalc.ruleId());
    assertEquals(new BigDecimal("9.00"), fallbackCalc.taxAmount());

    // Unknown jurisdiction returns TAX_RULE_NOT_EFFECTIVE
    BusinessException missingEx = assertThrows(BusinessException.class, () -> queries.handle(
        new TaxQueries.CalculateTaxQuery(
            10L, "JP", "RENT", NOW, new BigDecimal("100.00"), "JPY", AmountMode.NET)));
    assertEquals(TaxErrors.RULE_NOT_EFFECTIVE.code(), missingEx.error().code());

    // Saga supersedes old tenant rule and publishes next version
    TaxRuleDto nextDraft = commands.handle(new TaxCommands.CreateTaxRuleCommand(
        10L, false, 10L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE, new BigDecimal("0.06"), T2, null));
    var outcome = saga.execute(
        new TaxCommands.PublishTaxRuleCommand(10L, false, 10L, nextDraft.id(), nextDraft.versionNo(), "v2"),
        new TaxCommands.ChangeTaxRuleStatusCommand(10L, false, 10L, tenantActive.id(), tenantActive.versionNo(), "superseded by v2"));
    assertEquals(TaxRuleStatus.SUPERSEDED, outcome.supersededRule().status());
    assertEquals(TaxRuleStatus.ACTIVE, outcome.publishedRule().status());
    assertEquals(List.of(
        TaxRulePublicationSaga.SagaStep.SUPERSEDE_PREDECESSOR,
        TaxRulePublicationSaga.SagaStep.PUBLISH_NEW_RULE), outcome.completedSteps());
    assertEquals(SagaStatus.COMPLETED, saga.findSaga(10L, nextDraft.id(), nextDraft.versionNo()).orElseThrow().status());

    // Snapshot reversal negates amounts without mutating original snapshot
    TaxRule ruleObj = ruleRepo.findById(10L, nextDraft.id()).orElseThrow();
    TaxSnapshot snapshot = TaxSnapshot.from(ruleObj,
        TaxCalculator.calculate(ruleObj, new BigDecimal("100.00"), "CNY", AmountMode.NET));
    TaxSnapshotDto dto = TaxDtoAssembler.toSnapshotDto(snapshot);
    TaxSnapshotDto reversed = dto.negateForReversal();
    assertEquals(new BigDecimal("100.00"), dto.netAmount());
    assertEquals(new BigDecimal("-100.00"), reversed.netAmount());
    assertEquals(new BigDecimal("-6.00"), reversed.taxAmount());
    assertEquals(new BigDecimal("-106.00"), reversed.grossAmount());
  }

  private static final class InMemoryRuleRepo implements TaxRuleRepository {
    private final Map<Long, TaxRule> store = new ConcurrentHashMap<>();

    @Override
    public Optional<TaxRule> findById(long tenantId, long ruleId) {
      TaxRule rule = store.get(ruleId);
      return (rule != null && rule.tenantId() == tenantId) ? Optional.of(rule) : Optional.empty();
    }

    @Override
    public List<TaxRule> findActiveForScope(long tenantId, String jurisdictionCode, String taxCategoryCode) {
      return store.values().stream()
          .filter(r -> r.tenantId() == tenantId
              && r.jurisdictionCode().equals(jurisdictionCode)
              && r.taxCategoryCode().equals(taxCategoryCode)
              && r.status() == TaxRuleStatus.ACTIVE)
          .toList();
    }

    @Override
    public Optional<TaxRule> findEffectiveWithFallback(
        long tenantId, String jurisdictionCode, String taxCategoryCode, Instant businessTime) {
      return TaxRuleResolutionSpecification.resolveEffective(
          store.values(), tenantId, jurisdictionCode, taxCategoryCode, businessTime);
    }

    @Override
    public List<TaxRule> listByTenant(long tenantId, String taxCategoryCode, TaxRuleStatus status) {
      return store.values().stream()
          .filter(r -> r.tenantId() == tenantId)
          .filter(r -> taxCategoryCode == null || r.taxCategoryCode().equals(taxCategoryCode))
          .filter(r -> status == null || r.status() == status)
          .toList();
    }

    @Override
    public int nextVersionNo(long tenantId, String jurisdictionCode, String taxCategoryCode) {
      return store.values().stream()
          .filter(r -> r.tenantId() == tenantId
              && r.jurisdictionCode().equals(jurisdictionCode)
              && r.taxCategoryCode().equals(taxCategoryCode))
          .mapToInt(TaxRule::versionNo)
          .max()
          .orElse(0) + 1;
    }

    @Override
    public void save(TaxRule rule) {
      store.put(rule.id(), rule);
    }

    @Override
    public boolean updateStatusCas(
        long tenantId, long ruleId, int expectedVersionNo,
        TaxRuleStatus expectedStatus, TaxRuleStatus newStatus, Instant updatedAt) {
      TaxRule existing = store.get(ruleId);
      if (existing == null || existing.tenantId() != tenantId
          || existing.versionNo() != expectedVersionNo || existing.status() != expectedStatus) {
        return false;
      }
      store.put(ruleId, TaxRule.reconstitute(
          existing.id(), existing.tenantId(), existing.jurisdictionCode(), existing.taxCategoryCode(),
          existing.taxMode(), existing.taxRate(), existing.effectiveFrom(), existing.effectiveUntil(),
          existing.versionNo(), newStatus));
      return true;
    }
  }

  private static final class InMemoryCategoryRepo implements TaxCategoryRepository {
    private final Map<Long, TaxCategory> store = new ConcurrentHashMap<>();

    @Override
    public Optional<TaxCategory> findByCode(long tenantId, String categoryCode) {
      return store.values().stream()
          .filter(c -> (c.tenantId() == tenantId || c.tenantId() == 0L) && c.categoryCode().equals(categoryCode))
          .findFirst();
    }

    @Override
    public Optional<TaxCategory> findById(long tenantId, long categoryId) {
      TaxCategory cat = store.get(categoryId);
      return (cat != null && cat.tenantId() == tenantId) ? Optional.of(cat) : Optional.empty();
    }

    @Override
    public List<TaxCategory> listVisibleToTenant(long tenantId) {
      return store.values().stream()
          .filter(c -> c.tenantId() == tenantId || c.tenantId() == 0L)
          .toList();
    }

    @Override
    public void save(TaxCategory category) {
      store.put(category.id(), category);
    }

    @Override
    public boolean updateActiveStatus(long tenantId, long categoryId, boolean active) {
      TaxCategory cat = store.get(categoryId);
      if (cat == null || cat.tenantId() != tenantId) {
        return false;
      }
      if (!active) {
        cat.deactivate();
      }
      return true;
    }
  }
}
