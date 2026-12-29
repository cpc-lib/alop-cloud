package cc.ivera.alop.framework.saga;

/** Forward action of one saga step. Implementations must be idempotent for a given attempt key. */
@FunctionalInterface
public interface SagaStepHandler {

  SagaStepResult apply(SagaContext context);
}
