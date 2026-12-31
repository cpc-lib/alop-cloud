package cc.ivera.alop.payment.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.framework.lock.DistributedLockClient;
import cc.ivera.alop.framework.lock.InMemoryDistributedLockClient;
import cc.ivera.alop.framework.lock.LockLease;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import cc.ivera.alop.payment.application.service.PaymentProviderQueryPort;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class PaymentUnknownQueryJobSchedulerTest {

  @Test
  void skipsCycleWhenAnotherReplicaHoldsDistributedLease() {
    InMemoryDistributedLockClient lockClient = new InMemoryDistributedLockClient();
    AtomicInteger paymentCalls = new AtomicInteger();
    AtomicInteger refundCalls = new AtomicInteger();
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:pay_unknown_lock_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL");
    PaymentLifecycleService stubLifecycle = new PaymentLifecycleService(ds) {
      @Override
      public int reconcileUnknownPayments(PaymentProviderQueryPort queryPort, int batchSize) {
        paymentCalls.incrementAndGet();
        return 0;
      }

      @Override
      public int reconcileUnknownRefunds(PaymentProviderQueryPort queryPort, int batchSize) {
        refundCalls.incrementAndGet();
        return 0;
      }
    };

    var scheduler = new PaymentUnknownQueryJobConfiguration.PaymentUnknownQueryJobScheduler(
        stubLifecycle, PaymentProviderQueryPort.unknownOnly(), 25, lockClient, Duration.ofSeconds(30));

    // Another replica currently owns the lease -> cycle must be skipped without calling provider
    lockClient.tryAcquire("job:unknown-query:payment-order-refund", "replica-other", Duration.ofSeconds(30));
    scheduler.run();
    assertEquals(0, paymentCalls.get());
    assertEquals(0, refundCalls.get());

    // Once released -> cycle acquires lease, runs once, and releases cleanly
    lockClient.release("job:unknown-query:payment-order-refund", "replica-other");
    scheduler.run();
    assertEquals(1, paymentCalls.get());
    assertEquals(1, refundCalls.get());

    // Lease store exception fails closed (skips cycle rather than thundering-herd)
    DistributedLockClient failingLock = new DistributedLockClient() {
      @Override
      public Optional<LockLease> tryAcquire(String key, String ownerId, Duration ttl) {
        throw new IllegalStateException("redis unreachable");
      }

      @Override
      public boolean release(String key, String ownerId) {
        return false;
      }
    };
    var failClosedScheduler = new PaymentUnknownQueryJobConfiguration.PaymentUnknownQueryJobScheduler(
        stubLifecycle, PaymentProviderQueryPort.unknownOnly(), 25, failingLock, Duration.ofSeconds(30));
    failClosedScheduler.run();
    assertEquals(1, paymentCalls.get());
    assertEquals(1, refundCalls.get());
  }
}
