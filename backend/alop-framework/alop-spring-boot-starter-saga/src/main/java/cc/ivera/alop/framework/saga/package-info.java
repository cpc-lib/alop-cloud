/**
 * Durable saga kernel: persisted saga headers and steps, a resumable state machine with reverse-order
 * compensation, and a reconciliation job that re-drives due or abandoned sagas.
 *
 * <p>Business services own their Flyway schema for {@code saga_instance} / {@code saga_step} and
 * register {@link cc.ivera.alop.framework.saga.SagaDefinition}s describing their own steps.
 */
package cc.ivera.alop.framework.saga;
