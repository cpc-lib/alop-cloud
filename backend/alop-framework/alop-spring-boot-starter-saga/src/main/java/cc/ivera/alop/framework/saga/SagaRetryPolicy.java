package cc.ivera.alop.framework.saga;

/**
 * Retry envelope for saga steps. Backoff is computed in Java so the persistence layer stays free of
 * database-specific date arithmetic and remains testable with a fixed clock.
 */
public record SagaRetryPolicy(int baseDelaySeconds, int maxAttempts) {

  public SagaRetryPolicy {
    if (baseDelaySeconds <= 0) {
      throw new IllegalArgumentException("baseDelaySeconds must be positive");
    }
    if (maxAttempts <= 0) {
      throw new IllegalArgumentException("maxAttempts must be positive");
    }
  }

  public static SagaRetryPolicy defaults() {
    return new SagaRetryPolicy(5, 5);
  }

  /** Exponential backoff capped at {@code baseDelaySeconds * 2^10}. */
  public long delaySeconds(int attempt) {
    int exponent = Math.min(Math.max(attempt - 1, 0), 10);
    return (long) baseDelaySeconds << exponent;
  }
}
