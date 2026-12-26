package cc.ivera.alop.ap.infrastructure.client;

import cc.ivera.alop.ap.application.saga.PayoutProviderPort;
import cc.ivera.alop.ap.domain.model.Money;

/**
 * Fail-safe default {@link PayoutProviderPort} returning {@code UNKNOWN} when no external
 * bank/provider channel is configured, never fabricating payout {@code SUCCESS}.
 */
public class StubPayoutProviderAdapter implements PayoutProviderPort {

  @Override
  public PayoutSubmitResponse submitPayout(
      long tenantId,
      String payoutNo,
      String channel,
      String providerRequestNo,
      Money amount) {
    return PayoutSubmitResponse.unknown("payout provider channel not configured");
  }
}
