package cc.ivera.alop.framework.saga;

/**
 * Sink for sagas that require a human. Implementations may emit metrics or alerts; the default is a
 * no-op so the kernel stays usable before monitoring is wired.
 */
@FunctionalInterface
public interface SagaAlertSink {

  void onManualIntervention(SagaInstance saga, String reason);

  static SagaAlertSink noop() {
    return (saga, reason) -> {
    };
  }
}
