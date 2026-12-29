package cc.ivera.alop.framework.saga;

/** Compensating action of one saga step. Must be idempotent; throwing parks the saga for a human. */
@FunctionalInterface
public interface SagaCompensationHandler {

  void compensate(SagaContext context);
}
