package com.company.alop.agreement.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.domain.saga.AgreementSignSaga;
import com.company.alop.agreement.domain.saga.ResourceTransferSaga;
import com.company.alop.agreement.support.InMemoryAgreementRepositories;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AgreementSagaCoordinatorTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");

  private InMemoryAgreementRepositories repos;
  private AgreementSignSagaCoordinator signCoordinator;
  private ResourceTransferSagaCoordinator transferCoordinator;
  private FakeReservationPort port;

  @BeforeEach
  void setUp() {
    repos = new InMemoryAgreementRepositories();
    port = new FakeReservationPort();
    AtomicLong ids = new AtomicLong(500);
    signCoordinator = new AgreementSignSagaCoordinator(repos.signSagas, port, ids::incrementAndGet);
    transferCoordinator = new ResourceTransferSagaCoordinator(repos.transferSagas, ids::incrementAndGet);
  }

  @Test
  void signSagaStartsIdempotentlyAndCommitsAssetThenLocal() {
    AgreementSignSaga saga = signCoordinator.startOrResume(100L, 10L, 20L, "req-1", NOW);
    AgreementSignSaga again = signCoordinator.startOrResume(100L, 10L, 20L, "req-1", NOW);
    assertEquals(saga.id(), again.id());
    assertEquals(1, repos.signSagas.rows.size());

    port.commitResult = ReservationCommitPort.Result.COMMITTED;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMITTED, saga.status());
    assertEquals(1, port.commitCalls.get());

    assertTrue(signCoordinator.commitLocalSign(saga, () -> {}, NOW));
    assertEquals(AgreementSignSaga.Status.SIGNED, saga.status());
    assertEquals(0, port.releaseCalls.get());
  }

  @Test
  void unknownAssetOutcomeQueriesInsteadOfBlindRetry() {
    AgreementSignSaga saga = signCoordinator.startOrResume(100L, 10L, 20L, "req-2", NOW);
    port.commitResult = ReservationCommitPort.Result.UNKNOWN;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMIT_UNKNOWN, saga.status());
    assertEquals(1, port.commitCalls.get());

    port.queryResult = ReservationCommitPort.Result.UNKNOWN;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMIT_UNKNOWN, saga.status());
    assertEquals(1, port.commitCalls.get());
    assertEquals(1, port.queryCalls.get());

    port.queryResult = ReservationCommitPort.Result.COMMITTED;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMITTED, saga.status());
    assertEquals(1, port.commitCalls.get());
    assertEquals(2, port.queryCalls.get());
  }

  @Test
  void assetCommitFailureMarksSagaFailed() {
    AgreementSignSaga saga = signCoordinator.startOrResume(100L, 10L, 20L, "req-3", NOW);
    port.commitResult = ReservationCommitPort.Result.FAILED;
    saga = signCoordinator.advance(saga, NOW);
    assertEquals(AgreementSignSaga.Status.FAILED, saga.status());
    assertEquals(0, port.releaseCalls.get());
  }

  @Test
  void localCommitFailureCompensatesWithIdempotentRelease() {
    AgreementSignSaga saga = signCoordinator.startOrResume(100L, 10L, 20L, "req-4", NOW);
    port.commitResult = ReservationCommitPort.Result.COMMITTED;
    saga = signCoordinator.advance(saga, NOW);
    boolean committed = signCoordinator.commitLocalSign(
        saga, () -> { throw new IllegalStateException("local db failure"); }, NOW);
    assertFalse(committed);
    assertEquals(AgreementSignSaga.Status.COMPENSATED, saga.status());
    assertEquals("local db failure", saga.lastError());
    assertEquals(1, port.releaseCalls.get());
    assertEquals("req-4", port.lastReleaseRequestId);
  }

  @Test
  void transferSagaCommitsTargetThenExecutesOrderedSteps() {
    ResourceTransferSaga saga = transferCoordinator.start(100L, 30L, 10L, 300L, 301L, NOW);
    assertEquals(saga.id(), transferCoordinator.start(100L, 30L, 10L, 300L, 301L, NOW).id());

    assertTrue(transferCoordinator.commitTarget(saga, () -> {}, NOW));
    assertEquals(ResourceTransferSaga.Status.TARGET_COMMITTED, saga.status());
    List<String> steps = new ArrayList<>();
    assertTrue(transferCoordinator.moveOutSource(saga, false, () -> steps.add("SOURCE_OUT"), NOW));
    transferCoordinator.completeRemaining(
        saga, () -> steps.add("TARGET_IN"), () -> steps.add("OCCUPANCY"),
        () -> steps.add("BILLING"), NOW);
    assertEquals(List.of("SOURCE_OUT", "TARGET_IN", "OCCUPANCY", "BILLING"), steps);
    assertEquals(ResourceTransferSaga.Status.COMPLETED, saga.status());
    assertTrue(saga.sourceReleased());
  }

  @Test
  void transferSagaFailureKeepsSourceUntouched() {
    ResourceTransferSaga saga = transferCoordinator.start(100L, 31L, 10L, 300L, 301L, NOW);
    assertFalse(transferCoordinator.commitTarget(
        saga, () -> { throw new IllegalStateException("target conflict"); }, NOW));
    assertEquals(ResourceTransferSaga.Status.FAILED, saga.status());
    assertFalse(saga.sourceReleased());
    AtomicInteger sourceCalls = new AtomicInteger();
    assertFalse(transferCoordinator.moveOutSource(saga, false, sourceCalls::incrementAndGet, NOW));
    assertEquals(0, sourceCalls.get());
  }

  private static final class FakeReservationPort implements ReservationCommitPort {
    Result commitResult = Result.COMMITTED;
    Result queryResult = Result.UNKNOWN;
    final AtomicInteger commitCalls = new AtomicInteger();
    final AtomicInteger queryCalls = new AtomicInteger();
    final AtomicInteger releaseCalls = new AtomicInteger();
    String lastReleaseRequestId;

    @Override public Result commitReservation(long tenantId, long reservationId, long agreementId, String requestId) {
      commitCalls.incrementAndGet();
      return commitResult;
    }
    @Override public Result queryCommitStatus(long tenantId, long reservationId, String requestId) {
      queryCalls.incrementAndGet();
      return queryResult;
    }
    @Override public void releaseCommittedReservation(long tenantId, long reservationId, String requestId) {
      releaseCalls.incrementAndGet();
      lastReleaseRequestId = requestId;
    }
  }
}
