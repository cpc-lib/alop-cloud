package com.company.alop.tax.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.tax.api.dto.CalculateTaxRequest;
import com.company.alop.tax.api.enums.AmountMode;
import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.application.query.TaxQueryHandler;
import com.company.alop.tax.domain.event.TaxRulePublishedDomainEvent;
import com.company.alop.tax.domain.taxcategory.TaxCategory;
import com.company.alop.tax.domain.taxrule.TaxRule;
import com.company.alop.tax.infrastructure.client.HttpTaxClientConfig;
import com.company.alop.tax.infrastructure.client.LocalTaxClientAdapter;
import com.company.alop.tax.infrastructure.integration.TaxCalculationAuditAdapter;
import com.company.alop.tax.infrastructure.integration.TaxMetricsRecorder;
import com.company.alop.tax.infrastructure.mq.TaxEventEnvelope;
import com.company.alop.tax.infrastructure.mq.TaxOutboxEventPublisher;
import com.company.alop.tax.infrastructure.persistence.converter.TaxCategoryPersistenceConverter;
import com.company.alop.tax.infrastructure.persistence.converter.TaxRulePersistenceConverter;
import com.company.alop.tax.infrastructure.persistence.mapper.TaxMapper;
import com.company.alop.tax.infrastructure.persistence.repository.JdbcTaxCategoryRepository;
import com.company.alop.tax.infrastructure.persistence.repository.MybatisTaxRuleRepository;
import com.company.alop.tax.interfaces.internal.TaxInternalQueryFacade;
import com.company.alop.tax.interfaces.mq.TaxDomainEventMessage;
import com.company.alop.tax.interfaces.mq.TaxRuleEventPublisherBridge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class TaxInfrastructureAndInterfacesTest {

  private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");
  private static final Instant FROM = Instant.parse("2026-01-01T00:00:00Z");

  @Test
  void convertersRoundTripDomainAggregatesAndStatus() {
    TaxRule rule = TaxRule.reconstitute(1L, 10L, "CN", "RENT", TaxMode.TAX_INCLUSIVE,
        new BigDecimal("0.09"), FROM, null, 2, TaxRuleStatus.SUPERSEDED);
    var entity = TaxRulePersistenceConverter.toEntity(rule, NOW);
    TaxRule restored = TaxRulePersistenceConverter.toDomain(entity);
    assertEquals(TaxRuleStatus.SUPERSEDED, restored.status());
    assertEquals(new BigDecimal("0.09000000"), restored.taxRate());
    assertEquals(TaxMode.TAX_EXCLUSIVE, TaxRulePersistenceConverter.parseTaxMode("EXCLUSIVE"));
    assertEquals(TaxMode.NON_TAXABLE, TaxRulePersistenceConverter.parseTaxMode("TAX_EXEMPT"));

    TaxCategory category = TaxCategory.active(5L, 0L, "RENT", "Rent");
    category.deactivate();
    TaxCategory restoredCat = TaxCategoryPersistenceConverter.toDomain(
        TaxCategoryPersistenceConverter.toEntity(category, NOW));
    assertFalse(restoredCat.active());
    assertEquals("RENT", restoredCat.categoryCode());

    assertTrue(TaxCalculationAuditAdapter.toRuleAuditJson(rule).contains("\"status\":\"SUPERSEDED\""));
  }

  @Test
  void persistenceRepositoriesClientFacadeAndMetricsWorkEndToEnd() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:tax_infra_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tax_rule (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, jurisdiction_code VARCHAR(64) NOT NULL, tax_category_code VARCHAR(64) NOT NULL, tax_mode VARCHAR(32) NOT NULL, tax_rate DECIMAL(20,8) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, version_no INT NOT NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE tax_category (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, category_code VARCHAR(64) NOT NULL, category_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }

    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    SqlSessionFactory ssf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(TaxMapper.class), List.of("mapper/TaxMapper.xml"));
    MybatisTaxRuleRepository ruleRepo = new MybatisTaxRuleRepository(ssf, clock);
    JdbcTaxCategoryRepository categoryRepo = new JdbcTaxCategoryRepository(ds, clock);

    categoryRepo.save(TaxCategory.active(1L, 0L, "RENT", "Rent"));
    assertEquals(1, categoryRepo.listVisibleToTenant(10L).size());
    assertTrue(categoryRepo.updateActiveStatus(0L, 1L, false));
    assertFalse(categoryRepo.findByCode(10L, "RENT").orElseThrow().active());

    TaxRule draft = TaxRule.draft(11L, 0L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.09"), FROM, null, 1);
    ruleRepo.save(draft);
    assertEquals(2, ruleRepo.nextVersionNo(0L, "CN", "RENT"));
    assertTrue(ruleRepo.updateStatusCas(0L, 11L, 1, TaxRuleStatus.DRAFT, TaxRuleStatus.ACTIVE, NOW));

    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    TaxMetricsRecorder metrics = new TaxMetricsRecorder(registry);
    TaxQueryHandler queryHandler = new TaxQueryHandler(ruleRepo, categoryRepo);
    TaxInternalQueryFacade facade = new TaxInternalQueryFacade(queryHandler, metrics);
    LocalTaxClientAdapter client = new LocalTaxClientAdapter(queryHandler);

    var calc = facade.calculate(new CalculateTaxRequest(
        10L, "CN", "RENT", NOW, new BigDecimal("100.00"), "CNY", AmountMode.NET));
    assertEquals(new BigDecimal("109.00"), calc.grossAmount());
    assertEquals(1.0, registry.counter("tax_calculate_total", "mode", "TAX_EXCLUSIVE").count());

    assertThrows(BusinessException.class, () -> facade.calculate(new CalculateTaxRequest(
        10L, "DE", "RENT", NOW, new BigDecimal("100.00"), "EUR", AmountMode.NET)));
    assertEquals(1.0, registry.counter("tax_rule_not_effective_total").count());

    assertTrue(client.resolveEffectiveRule(10L, "CN", "RENT", NOW).isPresent());
    assertThrows(IllegalArgumentException.class, () -> new HttpTaxClientConfig(
        " ", Duration.ofSeconds(1), Duration.ofSeconds(2), null));
  }

  @Test
  void outboxPublisherAndMqBridgeSerializeAndDeduplicateEvents() {
    List<TaxEventEnvelope> envelopes = new ArrayList<>();
    List<TaxDomainEventMessage> messages = new ArrayList<>();
    TaxOutboxEventPublisher outbox = new TaxOutboxEventPublisher(envelopes::add);
    TaxRuleEventPublisherBridge bridge = new TaxRuleEventPublisherBridge(
        messages::add, Clock.fixed(NOW, ZoneOffset.UTC));

    TaxRule rule = TaxRule.reconstitute(42L, 0L, "CN", "RENT", TaxMode.TAX_EXCLUSIVE,
        new BigDecimal("0.09"), FROM, null, 1, TaxRuleStatus.ACTIVE);
    outbox.publish(TaxRulePublishedDomainEvent.from("evt-1", rule, NOW));

    assertEquals(1, envelopes.size());
    TaxEventEnvelope env = envelopes.get(0);
    assertEquals("tax.rule.published.v1", env.eventType());
    assertTrue(env.payloadJson().contains("\"scope\":\"platform\""));
    assertTrue(bridge.dispatch(env));
    assertFalse(bridge.dispatch(env));
    assertEquals(1, messages.size());
  }
}
