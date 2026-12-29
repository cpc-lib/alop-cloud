package cc.ivera.alop.invoice.application.saga;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.invoice.api.event.InvoiceEventTypes;
import cc.ivera.alop.invoice.application.command.ApplyNotificationDeliveryResultCommand;
import cc.ivera.alop.invoice.application.command.CreateInvoiceEmailDeliveryCommand;
import cc.ivera.alop.invoice.domain.delivery.DeliveryInstruction;
import cc.ivera.alop.invoice.domain.delivery.DeliveryInstructionStatus;
import cc.ivera.alop.invoice.domain.event.InvoiceDeliveryRequestedDomainEvent;
import cc.ivera.alop.invoice.domain.model.InvoiceErrors;
import cc.ivera.alop.invoice.domain.policy.EmailDeliveryPolicy;
import cc.ivera.alop.invoice.domain.repository.DeliveryInstructionRepository;
import cc.ivera.alop.invoice.domain.specification.AutoDeliveryDeduplicationSpecification;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Durable Saga coordinating invoice email delivery instructions and notification result application.
 * Guarantees that email failures/bounces never revert {@code Invoice.status=ISSUED}.
 */
public final class InvoiceEmailDeliverySaga {

  public static final String SAGA_TYPE = "invoice.email_delivery";
  public static final String STEP_CREATE_INSTRUCTION = "create_and_queue_delivery";
  public static final String STEP_EMIT_DELIVERY_EVENT = "emit_delivery_requested_event";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record DeliveryCreationOutcome(
      boolean created,
      boolean deduplicated,
      String dedupKey,
      DeliveryInstruction instruction,
      InvoiceDeliveryRequestedDomainEvent event) {}

  public record DeliveryPayload(
      long tenantId,
      long invoiceId,
      long applicationId,
      long instructionId,
      String source,
      String templateCode,
      String dedupKey) {}

  private final DeliveryInstructionRepository repository;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;
  private final AutoDeliveryDeduplicationSpecification deduplication = new AutoDeliveryDeduplicationSpecification();

  public InvoiceEmailDeliverySaga(
      DeliveryInstructionRepository repository,
      LongSupplier idGenerator,
      Clock clock,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.repository = Objects.requireNonNull(repository, "repository");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor");
  }

  public DeliveryCreationOutcome requestDelivery(
      CreateInvoiceEmailDeliveryCommand cmd,
      Set<String> existingAutoDedupKeys,
      int maxRecipients) {
    EmailDeliveryPolicy.validateRecipients(cmd.recipients(), maxRecipients);
    String recipientHash = EmailDeliveryPolicy.computeRecipientSetHash(cmd.recipients());
    String dedupKey = "AUTO_AFTER_ISSUE".equals(cmd.source())
        ? EmailDeliveryPolicy.autoDeliveryDedupKey(cmd.tenantId(), cmd.invoiceId(), recipientHash)
        : null;

    if (dedupKey != null && deduplication.isDuplicate(dedupKey, existingAutoDedupKeys)) {
      return new DeliveryCreationOutcome(false, true, dedupKey, null, null);
    }

    long instructionId = idGenerator.getAsLong();
    String sagaKey = dedupKey != null ? dedupKey : "manual:" + instructionId;
    if (dedupKey != null && findSaga(cmd.tenantId(), sagaKey).filter(s -> s.status().isTerminal()).isPresent()) {
      return new DeliveryCreationOutcome(false, true, dedupKey, null, null);
    }

    String templateCode = (cmd.templateCode() == null || cmd.templateCode().isBlank())
        ? "INVOICE_EMAIL_DEFAULT"
        : cmd.templateCode().trim();
    String source = cmd.source() == null ? "MANUAL_RESEND" : cmd.source();
    DeliveryPayload payload = new DeliveryPayload(
        cmd.tenantId(), cmd.invoiceId(), cmd.applicationId(), instructionId,
        source, templateCode, dedupKey);

    AtomicReference<DeliveryInstruction> instructionRef = new AtomicReference<>();
    AtomicReference<InvoiceDeliveryRequestedDomainEvent> eventRef = new AtomicReference<>();
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_CREATE_INSTRUCTION,
            1,
            ctx -> {
              var now = clock.instant();
              DeliveryInstruction instruction =
                  DeliveryInstruction.created(instructionId, cmd.tenantId(), cmd.invoiceId(), now);
              instruction.queue();
              repository.save(instruction);
              instructionRef.set(instruction);
              return SagaStepResult.completed();
            },
            ctx -> repository.findById(cmd.tenantId(), instructionId).ifPresent(inst -> {
              if (inst.status() == DeliveryInstructionStatus.QUEUED) {
                inst.startSending();
                inst.fail();
                repository.save(inst);
              }
            })),
        new SagaDefinition.Step(
            STEP_EMIT_DELIVERY_EVENT,
            2,
            ctx -> {
              var now = clock.instant();
              eventRef.set(new InvoiceDeliveryRequestedDomainEvent(
                  UUID.randomUUID().toString(),
                  cmd.tenantId(),
                  instructionId,
                  cmd.invoiceId(),
                  cmd.applicationId(),
                  source,
                  templateCode,
                  now));
              return SagaStepResult.completed();
            },
            null));

    withConnection(conn -> sagaExecutor.advance(
        conn, definition, cmd.tenantId(), sagaKey, toJson(payload)));
    return new DeliveryCreationOutcome(true, false, dedupKey, instructionRef.get(), eventRef.get());
  }

  public Optional<DeliveryInstructionStatus> applyNotificationResult(
      ApplyNotificationDeliveryResultCommand cmd) {
    DeliveryInstruction instruction = repository.findById(cmd.tenantId(), cmd.instructionId())
        .orElseThrow(() -> new BusinessException(InvoiceErrors.INVALID_STATE));
    if (instruction.status() == DeliveryInstructionStatus.QUEUED) {
      instruction.startSending();
    }
    switch (cmd.eventType()) {
      case InvoiceEventTypes.NOTIFICATION_DELIVERY_SENT -> instruction.sent();
      case InvoiceEventTypes.NOTIFICATION_DELIVERY_FAILED,
           InvoiceEventTypes.NOTIFICATION_DELIVERY_BOUNCED -> instruction.fail();
      default -> {
        return Optional.empty();
      }
    }
    repository.save(instruction);
    return Optional.of(instruction.status());
  }

  public Optional<SagaInstance> findSaga(long tenantId, String sagaKey) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, sagaKey));
  }

  public SagaDefinition recoveryDefinition() {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_CREATE_INSTRUCTION,
            1,
            ctx -> {
              DeliveryPayload p = fromJson(ctx.payloadJson(), DeliveryPayload.class);
              if (repository.findById(p.tenantId(), p.instructionId()).isEmpty()) {
                DeliveryInstruction instruction = DeliveryInstruction.created(
                    p.instructionId(), p.tenantId(), p.invoiceId(), clock.instant());
                instruction.queue();
                repository.save(instruction);
              }
              return SagaStepResult.completed();
            },
            null),
        new SagaDefinition.Step(
            STEP_EMIT_DELIVERY_EVENT,
            2,
            ctx -> SagaStepResult.completed(),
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
      throw new IllegalStateException("Durable invoice email delivery saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize invoice delivery saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize invoice delivery saga payload", ex);
    }
  }
}
