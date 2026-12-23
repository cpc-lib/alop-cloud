package com.company.alop.agreement.domain.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AgreementSagaTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");

  @Test
  void signSagaNeverBlindlyRetriesUnknownAssetOutcome() {
    AgreementSignSaga saga = AgreementSignSaga.start(1L, 100L, 10L, 20L, "req-1", NOW);
    saga.requestAssetCommit(NOW);
    saga.markAssetCommitUnknown("timeout", NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMIT_UNKNOWN, saga.status());
    assertTrue(saga.requiresAssetQuery());
    assertFalse(saga.canRetryAssetCommit());
    BusinessException ex = assertThrows(BusinessException.class, () -> saga.requestAssetCommit(NOW));
    assertEquals(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID.code(), ex.error().code());

    saga.resolveAssetCommitted(NOW);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMITTED, saga.status());
    saga.markSigned(NOW);
    assertEquals(AgreementSignSaga.Status.SIGNED, saga.status());
  }

  @Test
  void signSagaCompensatesAfterLocalFailureAndCannotCompensateTwice() {
    AgreementSignSaga saga = AgreementSignSaga.start(1L, 100L, 10L, 20L, "req-2", NOW);
    saga.requestAssetCommit(NOW);
    saga.resolveAssetCommitted(NOW);
    saga.markLocalCommitFailed("db error", NOW);
    assertEquals(AgreementSignSaga.Status.COMPENSATING, saga.status());
    assertEquals("db error", saga.lastError());
    saga.markCompensated(NOW);
    assertEquals(AgreementSignSaga.Status.COMPENSATED, saga.status());
    assertThrows(BusinessException.class, () -> saga.markCompensated(NOW));
  }

  @Test
  void transferSagaProtectsSourceUntilTargetCommittedOrEmergencyPolicy() {
    ResourceTransferSaga saga = ResourceTransferSaga.start(1L, 100L, 5L, 10L, 300L, 301L, NOW);
    saga.startTargetCommit(NOW);
    BusinessException ex = assertThrows(BusinessException.class, () -> saga.moveOutSource(false, NOW));
    assertEquals(AgreementErrors.RESOURCE_TRANSFER_INVALID_STATE.code(), ex.error().code());
    assertFalse(saga.sourceReleased());

    saga.moveOutSource(true, NOW);
    assertTrue(saga.sourceReleased());
    assertEquals(ResourceTransferSaga.Status.SOURCE_MOVED_OUT, saga.status());
    saga.markTargetMovedIn(NOW);
    saga.markOccupancySwitched(NOW);
    saga.markBillingAdjusted(NOW);
    saga.complete(NOW);
    assertEquals(ResourceTransferSaga.Status.COMPLETED, saga.status());
  }

  @Test
  void transferSagaNormalOrderAndCompensation() {
    ResourceTransferSaga saga = ResourceTransferSaga.start(1L, 100L, 5L, 10L, 300L, 301L, NOW);
    saga.startTargetCommit(NOW);
    saga.markTargetCommitted(NOW);
    saga.moveOutSource(false, NOW);
    saga.startCompensation("target move-in failed", NOW);
    assertEquals(ResourceTransferSaga.Status.COMPENSATING, saga.status());
    saga.markCompensated(NOW);
    assertEquals(ResourceTransferSaga.Status.COMPENSATED, saga.status());
    assertThrows(BusinessException.class, () -> saga.complete(NOW));
  }
}
