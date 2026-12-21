package com.company.alop.billing.infrastructure.config;

import com.company.alop.billing.infrastructure.persistence.mapper.BillingMapper;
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

/** Opt-in lock-free Claim-Token Outbox relay publishing billing.bill.issued.v1 to RabbitMQ. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.outbox.relay", name = "enabled", havingValue = "true")
public class BillingOutboxRelayConfiguration {

  @Bean
  TopicExchange billingOutboxEventsExchange(@Value("${alop.outbox.relay.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  OutboxRelay billingOutboxRelay(
      DataSource dataSource,
      JdbcOutboxStore outboxStore,
      RabbitTemplate rabbitTemplate,
      SnowflakeIdGenerator ids,
      @Value("${alop.outbox.relay.exchange:alop.events}") String exchange,
      @Value("${alop.outbox.relay.worker-label:alop-billing-relay}") String workerLabel,
      @Value("${alop.outbox.relay.batch-size:50}") int batchSize,
      @Value("${alop.outbox.relay.lease-seconds:30}") int leaseSeconds,
      @Value("${alop.outbox.relay.max-retries:8}") int maxRetries,
      @Value("${alop.outbox.relay.retry-delay-seconds:5}") int retryDelaySeconds,
      ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    Counter pub = registry == null ? null : registry.counter("alop.outbox.relay.events", "service", "alop-billing", "outcome", "published");
    Counter ret = registry == null ? null : registry.counter("alop.outbox.relay.events", "service", "alop-billing", "outcome", "retried");
    Counter dead = registry == null ? null : registry.counter("alop.outbox.relay.events", "service", "alop-billing", "outcome", "dead");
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
  BillingOutboxRelayScheduler billingOutboxRelayScheduler(OutboxRelay relay) {
    return new BillingOutboxRelayScheduler(relay);
  }

  @Bean
  BillingBacklogGaugePoller billingBacklogGaugePoller(
      SqlSessionFactory sqlSessionFactory, ObjectProvider<MeterRegistry> meterRegistryProvider) {
    return new BillingBacklogGaugePoller(sqlSessionFactory, meterRegistryProvider.getIfAvailable());
  }

  static final class BillingBacklogGaugePoller {
    private static final Logger log = LoggerFactory.getLogger(BillingBacklogGaugePoller.class);
    private final SqlSessionFactory sqlSessionFactory;
    private final AtomicLong pending = new AtomicLong();
    private final AtomicLong retry = new AtomicLong();
    private final AtomicLong dead = new AtomicLong();

    BillingBacklogGaugePoller(DataSource dataSource, MeterRegistry registry) {
      this(
          MybatisSqlSessionFactoryHelper.build(
              dataSource, List.of(BillingMapper.class), List.of("mapper/BillingMapper.xml")),
          registry);
    }

    BillingBacklogGaugePoller(SqlSessionFactory sqlSessionFactory, MeterRegistry registry) {
      this.sqlSessionFactory = sqlSessionFactory;
      if (registry != null) {
        Gauge.builder("alop.outbox.backlog", pending, AtomicLong::get)
            .tag("service", "alop-billing").tag("status", "PENDING").register(registry);
        Gauge.builder("alop.outbox.backlog", retry, AtomicLong::get)
            .tag("service", "alop-billing").tag("status", "RETRY").register(registry);
        Gauge.builder("alop.outbox.backlog", dead, AtomicLong::get)
            .tag("service", "alop-billing").tag("status", "DEAD").register(registry);
      }
    }

    @Scheduled(fixedDelayString = "${alop.observability.db-gauges.delay-ms:30000}")
    void refresh() {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        pending.set(mapper.countOutboxByStatus("PENDING"));
        retry.set(mapper.countOutboxByStatus("RETRY"));
        dead.set(mapper.countOutboxByStatus("DEAD"));
      } catch (Exception ex) {
        log.warn("Billing backlog gauge refresh failed: {}", ex.getMessage());
      }
    }
  }

  static final class BillingOutboxRelayScheduler {
    private static final Logger log = LoggerFactory.getLogger(BillingOutboxRelayScheduler.class);
    private final OutboxRelay relay;

    BillingOutboxRelayScheduler(OutboxRelay relay) {
      this.relay = relay;
    }

    @Scheduled(fixedDelayString = "${alop.outbox.relay.poll-delay-ms:2000}")
    void poll() {
      try {
        relay.relayOnce();
      } catch (Exception ex) {
        log.warn("Billing outbox relay cycle failed: {}", ex.getMessage());
      }
    }
  }
}
