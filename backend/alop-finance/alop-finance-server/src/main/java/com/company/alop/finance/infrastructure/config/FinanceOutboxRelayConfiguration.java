package com.company.alop.finance.infrastructure.config;

import com.company.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxRelay;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Opt-in lock-free Claim-Token Outbox relay publishing finance events to RabbitMQ. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.outbox.relay", name = "enabled", havingValue = "true")
public class FinanceOutboxRelayConfiguration {

  @Bean
  TopicExchange financeOutboxEventsExchange(@Value("${alop.outbox.relay.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  OutboxRelay financeOutboxRelay(
      DataSource dataSource,
      JdbcOutboxStore outboxStore,
      RabbitTemplate rabbitTemplate,
      SnowflakeIdGenerator ids,
      @Value("${alop.outbox.relay.exchange:alop.events}") String exchange,
      @Value("${alop.outbox.relay.worker-label:alop-finance-relay}") String workerLabel,
      @Value("${alop.outbox.relay.batch-size:50}") int batchSize,
      @Value("${alop.outbox.relay.lease-seconds:30}") int leaseSeconds,
      @Value("${alop.outbox.relay.max-retries:8}") int maxRetries,
      @Value("${alop.outbox.relay.retry-delay-seconds:5}") int retryDelaySeconds,
      ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    Counter pub = registry == null ? null : registry.counter("alop.outbox.relay.events", "service", "alop-finance", "outcome", "published");
    Counter ret = registry == null ? null : registry.counter("alop.outbox.relay.events", "service", "alop-finance", "outcome", "retried");
    Counter dead = registry == null ? null : registry.counter("alop.outbox.relay.events", "service", "alop-finance", "outcome", "dead");
    return new OutboxRelay(
        dataSource,
        outboxStore,
        claim -> rabbitTemplate.convertAndSend(exchange, claim.eventType(), claim.payloadJson()),
        ids::nextId,
        workerLabel,
        batchSize,
        leaseSeconds,
        maxRetries,
        retryDelaySeconds,
        registry == null ? null : report -> {
          pub.increment(report.published());
          ret.increment(report.retried());
          dead.increment(report.dead());
        });
  }

  @Bean
  FinanceOutboxRelayScheduler financeOutboxRelayScheduler(OutboxRelay relay) {
    return new FinanceOutboxRelayScheduler(relay);
  }

  @Bean
  FinanceBacklogGaugePoller financeBacklogGaugePoller(
      SqlSessionFactory sqlSessionFactory, ObjectProvider<MeterRegistry> meterRegistryProvider) {
    return new FinanceBacklogGaugePoller(sqlSessionFactory, meterRegistryProvider.getIfAvailable());
  }

  static final class FinanceBacklogGaugePoller {
    private static final Logger log = LoggerFactory.getLogger(FinanceBacklogGaugePoller.class);
    private final SqlSessionFactory sqlSessionFactory;
    private final AtomicLong pending = new AtomicLong();
    private final AtomicLong retry = new AtomicLong();
    private final AtomicLong dead = new AtomicLong();

    FinanceBacklogGaugePoller(DataSource dataSource, MeterRegistry registry) {
      this(
          MybatisSqlSessionFactoryHelper.build(
              dataSource, List.of(FinanceMapper.class), List.of("mapper/FinanceMapper.xml")),
          registry);
    }

    FinanceBacklogGaugePoller(SqlSessionFactory sqlSessionFactory, MeterRegistry registry) {
      this.sqlSessionFactory = sqlSessionFactory;
      if (registry != null) {
        Gauge.builder("alop.outbox.backlog", pending, AtomicLong::get)
            .tag("service", "alop-finance").tag("status", "PENDING").register(registry);
        Gauge.builder("alop.outbox.backlog", retry, AtomicLong::get)
            .tag("service", "alop-finance").tag("status", "RETRY").register(registry);
        Gauge.builder("alop.outbox.backlog", dead, AtomicLong::get)
            .tag("service", "alop-finance").tag("status", "DEAD").register(registry);
      }
    }

    @Scheduled(fixedDelayString = "${alop.observability.db-gauges.delay-ms:30000}")
    void refresh() {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        FinanceMapper mapper = session.getMapper(FinanceMapper.class);
        pending.set(mapper.countOutboxByStatus("PENDING"));
        retry.set(mapper.countOutboxByStatus("RETRY"));
        dead.set(mapper.countOutboxByStatus("DEAD"));
      } catch (Exception ex) {
        log.warn("Finance backlog gauge refresh failed: {}", ex.getMessage());
      }
    }
  }

  static final class FinanceOutboxRelayScheduler {
    private static final Logger log = LoggerFactory.getLogger(FinanceOutboxRelayScheduler.class);
    private final OutboxRelay relay;

    FinanceOutboxRelayScheduler(OutboxRelay relay) {
      this.relay = relay;
    }

    @Scheduled(fixedDelayString = "${alop.outbox.relay.poll-delay-ms:2000}")
    void poll() {
      try {
        relay.relayOnce();
      } catch (Exception ex) {
        log.warn("Finance outbox relay cycle failed: {}", ex.getMessage());
      }
    }
  }
}
