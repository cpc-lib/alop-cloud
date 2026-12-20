package com.company.alop.asset.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxRelay;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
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

/** Opt-in lock-free Claim-Token Outbox relay publishing asset events to RabbitMQ. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.outbox.relay", name = "enabled", havingValue = "true")
public class AssetOutboxRelayConfiguration {

  @Bean
  TopicExchange assetEventsExchange(@Value("${alop.outbox.relay.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  OutboxRelay assetOutboxRelay(
      DataSource dataSource,
      JdbcOutboxStore outboxStore,
      RabbitTemplate rabbitTemplate,
      SnowflakeIdGenerator ids,
      @Value("${alop.outbox.relay.exchange:alop.events}") String exchange,
      @Value("${alop.outbox.relay.worker-label:alop-asset-relay}") String workerLabel,
      @Value("${alop.outbox.relay.batch-size:50}") int batchSize,
      @Value("${alop.outbox.relay.lease-seconds:30}") int leaseSeconds,
      @Value("${alop.outbox.relay.max-retries:8}") int maxRetries,
      @Value("${alop.outbox.relay.retry-delay-seconds:5}") int retryDelaySeconds,
      ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    Counter pub = registry == null ? null : registry.counter("alop.outbox.relay.events", "service", "alop-asset", "outcome", "published");
    Counter ret = registry == null ? null : registry.counter("alop.outbox.relay.events", "service", "alop-asset", "outcome", "retried");
    Counter dead = registry == null ? null : registry.counter("alop.outbox.relay.events", "service", "alop-asset", "outcome", "dead");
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
  AssetOutboxRelayScheduler assetOutboxRelayScheduler(OutboxRelay relay) {
    return new AssetOutboxRelayScheduler(relay);
  }

  @Bean
  AssetBacklogGaugePoller assetBacklogGaugePoller(
      DataSource dataSource, ObjectProvider<MeterRegistry> meterRegistryProvider) {
    return new AssetBacklogGaugePoller(dataSource, meterRegistryProvider.getIfAvailable());
  }

  static final class AssetBacklogGaugePoller {
    private static final Logger log = LoggerFactory.getLogger(AssetBacklogGaugePoller.class);
    private final DataSource dataSource;
    private final AtomicLong pending = new AtomicLong();
    private final AtomicLong retry = new AtomicLong();
    private final AtomicLong dead = new AtomicLong();

    AssetBacklogGaugePoller(DataSource dataSource, MeterRegistry registry) {
      this.dataSource = dataSource;
      if (registry != null) {
        Gauge.builder("alop.outbox.backlog", pending, AtomicLong::get)
            .tag("service", "alop-asset").tag("status", "PENDING").register(registry);
        Gauge.builder("alop.outbox.backlog", retry, AtomicLong::get)
            .tag("service", "alop-asset").tag("status", "RETRY").register(registry);
        Gauge.builder("alop.outbox.backlog", dead, AtomicLong::get)
            .tag("service", "alop-asset").tag("status", "DEAD").register(registry);
      }
    }

    @Scheduled(fixedDelayString = "${alop.observability.db-gauges.delay-ms:30000}")
    void refresh() {
      try (Connection conn = dataSource.getConnection()) {
        pending.set(queryCount(conn, "SELECT COUNT(1) FROM mq_outbox WHERE status = 'PENDING'"));
        retry.set(queryCount(conn, "SELECT COUNT(1) FROM mq_outbox WHERE status = 'RETRY'"));
        dead.set(queryCount(conn, "SELECT COUNT(1) FROM mq_outbox WHERE status = 'DEAD'"));
      } catch (Exception ex) {
        log.warn("Asset backlog gauge refresh failed: {}", ex.getMessage());
      }
    }

    private static long queryCount(Connection conn, String sql) throws SQLException {
      try (PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong(1) : 0L;
      }
    }
  }

  static final class AssetOutboxRelayScheduler {
    private static final Logger log = LoggerFactory.getLogger(AssetOutboxRelayScheduler.class);
    private final OutboxRelay relay;

    AssetOutboxRelayScheduler(OutboxRelay relay) {
      this.relay = relay;
    }

    @Scheduled(fixedDelayString = "${alop.outbox.relay.poll-delay-ms:2000}")
    void poll() {
      try {
        relay.relayOnce();
      } catch (Exception ex) {
        log.warn("Asset outbox relay cycle failed: {}", ex.getMessage());
      }
    }
  }
}
