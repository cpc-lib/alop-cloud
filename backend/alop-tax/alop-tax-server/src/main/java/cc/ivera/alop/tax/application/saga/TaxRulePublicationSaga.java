package cc.ivera.alop.tax.application.saga;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.tax.api.dto.TaxRuleDto;
import cc.ivera.alop.tax.api.enums.TaxRuleStatus;
import cc.ivera.alop.tax.application.command.TaxCommandHandler;
import cc.ivera.alop.tax.application.command.TaxCommands;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Saga coordinating multi-step publication of a new tax rule version and optional
 * superseding of a predecessor rule through {@link DurableSagaExecutor}.
 */
public class TaxRulePublicationSaga {

  public static final String SAGA_TYPE = "tax.rule_publication";
  public static final String STEP_SUPERSEDE = "supersede_predecessor";
  public static final String STEP_PUBLISH = "publish_new_rule";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public enum SagaStep {
    SUPERSEDE_PREDECESSOR,
    PUBLISH_NEW_RULE
  }

  public record PublicationOutcome(
      TaxRuleDto publishedRule,
      TaxRuleDto supersededRule,
      List<SagaStep> completedSteps) {
    public PublicationOutcome {
      Objects.requireNonNull(publishedRule, "publishedRule must not be null");
      completedSteps = List.copyOf(completedSteps);
    }
  }

  public record PublicationPayload(
      long actorTenantId,
      boolean platformAdmin,
      long targetTenantId,
      long publishRuleId,
      int publishVersionNo,
      String publishReason,
      Long supersedeRuleId,
      Integer supersedeVersionNo,
      String supersedeReason) {}

  private final TaxCommandHandler commandHandler;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public TaxRulePublicationSaga(
      TaxCommandHandler commandHandler,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.commandHandler = Objects.requireNonNull(commandHandler, "commandHandler must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public PublicationOutcome execute(
      TaxCommands.PublishTaxRuleCommand publishCommand,
      TaxCommands.ChangeTaxRuleStatusCommand supersedePredecessorCommand) {
    Objects.requireNonNull(publishCommand, "publishCommand must not be null");
    long sagaTenantId = publishCommand.targetTenantId() > 0
        ? publishCommand.targetTenantId()
        : (publishCommand.actorTenantId() > 0 ? publishCommand.actorTenantId() : 1L);
    String sagaKey = publicationSagaKey(publishCommand.ruleId(), publishCommand.expectedVersionNo());

    List<SagaStep> steps = new ArrayList<>();
    AtomicReference<TaxRuleDto> supersededRef = new AtomicReference<>();
    AtomicReference<TaxRuleDto> publishedRef = new AtomicReference<>();
    AtomicReference<BusinessException> domainErr = new AtomicReference<>();

    SagaDefinition definition = buildDefinition(steps, supersededRef, publishedRef, domainErr);
    PublicationPayload payload = new PublicationPayload(
        publishCommand.actorTenantId(),
        publishCommand.platformAdmin(),
        publishCommand.targetTenantId(),
        publishCommand.ruleId(),
        publishCommand.expectedVersionNo(),
        publishCommand.reason(),
        supersedePredecessorCommand == null ? null : supersedePredecessorCommand.ruleId(),
        supersedePredecessorCommand == null ? null : supersedePredecessorCommand.expectedVersionNo(),
        supersedePredecessorCommand == null ? null : supersedePredecessorCommand.reason());

    withConnection(conn -> sagaExecutor.advance(
        conn, definition, sagaTenantId, sagaKey, toJson(payload)));

    if (domainErr.get() != null) {
      throw domainErr.get();
    }
    if (publishedRef.get() == null) {
      throw new IllegalStateException("Tax rule publication saga did not complete publication");
    }
    return new PublicationOutcome(publishedRef.get(), supersededRef.get(), steps);
  }

  public Optional<SagaInstance> findSaga(long tenantId, long ruleId, int versionNo) {
    long sagaTenantId = tenantId > 0 ? tenantId : 1L;
    return withConnection(conn ->
        sagaStore.findByKey(conn, sagaTenantId, SAGA_TYPE, publicationSagaKey(ruleId, versionNo)));
  }

  public SagaDefinition recoveryDefinition() {
    return buildDefinition(null, new AtomicReference<>(), new AtomicReference<>(), new AtomicReference<>());
  }

  public static String publicationSagaKey(long ruleId, int versionNo) {
    return "tax-pub:" + ruleId + ":v" + versionNo;
  }

  private SagaDefinition buildDefinition(
      List<SagaStep> steps,
      AtomicReference<TaxRuleDto> supersededRef,
      AtomicReference<TaxRuleDto> publishedRef,
      AtomicReference<BusinessException> domainErr) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_SUPERSEDE,
            1,
            ctx -> {
              PublicationPayload p = fromJson(ctx.payloadJson(), PublicationPayload.class);
              if (p.supersedeRuleId() == null) {
                return SagaStepResult.completed();
              }
              try {
                TaxRuleDto superseded = commandHandler.transitionStatus(
                    new TaxCommands.ChangeTaxRuleStatusCommand(
                        p.actorTenantId(), p.platformAdmin(), p.targetTenantId(),
                        p.supersedeRuleId(), p.supersedeVersionNo(), p.supersedeReason()),
                    TaxRuleStatus.SUPERSEDED);
                supersededRef.set(superseded);
                if (steps != null) {
                  steps.add(SagaStep.SUPERSEDE_PREDECESSOR);
                }
                return SagaStepResult.completed();
              } catch (BusinessException ex) {
                domainErr.set(ex);
                return SagaStepResult.compensate(ex.error().code());
              }
            },
            ctx -> {
              PublicationPayload p = fromJson(ctx.payloadJson(), PublicationPayload.class);
              if (p.supersedeRuleId() != null) {
                throw new IllegalStateException(
                    "Superseded tax rule " + p.supersedeRuleId() + " requires manual review to restore");
              }
            }),
        new SagaDefinition.Step(
            STEP_PUBLISH,
            2,
            ctx -> {
              PublicationPayload p = fromJson(ctx.payloadJson(), PublicationPayload.class);
              try {
                TaxRuleDto published = commandHandler.handle(new TaxCommands.PublishTaxRuleCommand(
                    p.actorTenantId(), p.platformAdmin(), p.targetTenantId(),
                    p.publishRuleId(), p.publishVersionNo(), p.publishReason()));
                publishedRef.set(published);
                if (steps != null) {
                  steps.add(SagaStep.PUBLISH_NEW_RULE);
                }
                return SagaStepResult.completed();
              } catch (BusinessException ex) {
                domainErr.set(ex);
                return SagaStepResult.compensate(ex.error().code());
              }
            },
            null));
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable tax rule publication saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize tax publication saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize tax publication saga payload", ex);
    }
  }
}
