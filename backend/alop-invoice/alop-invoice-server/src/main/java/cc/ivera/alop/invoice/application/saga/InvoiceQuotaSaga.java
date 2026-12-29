package cc.ivera.alop.invoice.application.saga;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.invoice.application.service.InvoiceQuotaReservationPort;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Invoice Quota Saga fulfilling V7.0 {@code architecture-baseline.md} Saga Business
 * Consistency (PROGRESS.md §0.0.4):
 *
 * <ol>
 *   <li>{@code reserve_finance_quota}: synchronously reserves invoiceable quota in Finance
 *       (reverse compensation releases the quota idempotently on issuance rejection/failure).</li>
 *   <li>{@code issue_invoice}: drives invoice issuance; {@code UNKNOWN} provider outcomes park in
 *       {@link cc.ivera.alop.framework.saga.SagaStatus#MANUAL_INTERVENTION} while keeping quota
 *       strictly reserved with zero blind retry.</li>
 *   <li>{@code confirm_invoice_quota}: records quota consumption / emits post-issue confirmation
 *       so crashes after issuance resume without re-calling the tax/invoice provider.</li>
 * </ol>
 */
public final class InvoiceQuotaSaga {

  public static final String SAGA_TYPE = "invoice.quota";
  public static final String STEP_RESERVE_QUOTA = "reserve_finance_quota";
  public static final String STEP_ISSUE_INVOICE = "issue_invoice";
  public static final String STEP_CONFIRM_QUOTA = "confirm_invoice_quota";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public enum IssueOutcomeKind {
    ISSUED,
    REJECTED,
    UNKNOWN,
    RETRYABLE_FAILURE
  }

  public record IssueOutcome(IssueOutcomeKind kind, String invoiceNo, String detail) {
    public static IssueOutcome issued(String invoiceNo) {
      return new IssueOutcome(IssueOutcomeKind.ISSUED, invoiceNo, null);
    }

    public static IssueOutcome rejected(String detail) {
      return new IssueOutcome(IssueOutcomeKind.REJECTED, null, detail);
    }

    public static IssueOutcome unknown(String detail) {
      return new IssueOutcome(IssueOutcomeKind.UNKNOWN, null, detail);
    }

    public static IssueOutcome retryableFailure(String detail) {
      return new IssueOutcome(IssueOutcomeKind.RETRYABLE_FAILURE, null, detail);
    }
  }

  @FunctionalInterface
  public interface InvoiceIssuer {
    IssueOutcome issue(QuotaSagaPayload payload);
  }

  @FunctionalInterface
  public interface QuotaConfirmHook {
    void confirm(QuotaSagaPayload payload);
  }

  public record QuotaSagaPayload(
      long tenantId,
      long invoiceApplicationId,
      long allocationId,
      BigDecimal amount,
      String invoiceNo) {

    QuotaSagaPayload withInvoiceNo(String newInvoiceNo) {
      return new QuotaSagaPayload(
          tenantId, invoiceApplicationId, allocationId, amount, newInvoiceNo);
    }
  }

  private final InvoiceQuotaReservationPort quotaPort;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public InvoiceQuotaSaga(
      InvoiceQuotaReservationPort quotaPort,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.quotaPort = Objects.requireNonNull(quotaPort, "quotaPort must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  /**
   * Executes the durable 3-step Invoice Quota Saga:
   * reserve quota in Finance → issue invoice → confirm quota consumption.
   */
  public SagaInstance execute(
      long tenantId,
      long invoiceApplicationId,
      long allocationId,
      BigDecimal amount,
      InvoiceIssuer issuer,
      QuotaConfirmHook confirmHook) {
    if (tenantId <= 0 || invoiceApplicationId <= 0 || allocationId <= 0) {
      throw new IllegalArgumentException("tenantId, invoiceApplicationId, and allocationId must be positive");
    }
    Objects.requireNonNull(amount, "amount must not be null");
    Objects.requireNonNull(issuer, "issuer must not be null");
    QuotaConfirmHook effectiveConfirm = confirmHook != null ? confirmHook : payload -> {};

    AtomicReference<BusinessException> businessFailure = new AtomicReference<>();
    SagaDefinition definition = buildDefinition(issuer, effectiveConfirm, businessFailure);
    QuotaSagaPayload payload =
        new QuotaSagaPayload(tenantId, invoiceApplicationId, allocationId, amount, null);
    SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, quotaSagaKey(invoiceApplicationId), toJson(payload)));
    if (businessFailure.get() != null) {
      throw businessFailure.get();
    }
    return instance;
  }

  /** Compensates a non-confirmed invoice quota saga, releasing reserved quota in Finance. */
  public SagaInstance compensate(long tenantId, long invoiceApplicationId) {
    SagaDefinition definition = recoveryDefinition(null, null);
    return withConnection(conn -> sagaExecutor.compensate(
        conn, definition, tenantId, quotaSagaKey(invoiceApplicationId)));
  }

  public Optional<SagaInstance> findSaga(long tenantId, long invoiceApplicationId) {
    return withConnection(conn ->
        sagaStore.findByKey(conn, tenantId, SAGA_TYPE, quotaSagaKey(invoiceApplicationId)));
  }

  /** Builds a durable {@link SagaDefinition} for registration in {@code SagaRecoveryJob}. */
  public SagaDefinition recoveryDefinition(
      InvoiceIssuer issuer, QuotaConfirmHook confirmHook) {
    InvoiceIssuer effectiveIssuer = issuer != null
        ? issuer
        : payload -> IssueOutcome.unknown(
            "Invoice issuance status requires provider reconciliation for app=" + payload.invoiceApplicationId());
    QuotaConfirmHook effectiveConfirm = confirmHook != null ? confirmHook : payload -> {};
    return buildDefinition(effectiveIssuer, effectiveConfirm, new AtomicReference<>());
  }

  public static String quotaSagaKey(long invoiceApplicationId) {
    return "quota:" + invoiceApplicationId;
  }

  private SagaDefinition buildDefinition(
      InvoiceIssuer issuer,
      QuotaConfirmHook confirmHook,
      AtomicReference<BusinessException> businessFailure) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_RESERVE_QUOTA,
            1,
            ctx -> {
              QuotaSagaPayload p = fromJson(ctx.payloadJson(), QuotaSagaPayload.class);
              try {
                quotaPort.reserveQuota(
                    p.tenantId(), p.invoiceApplicationId(), p.allocationId(), p.amount());
                return SagaStepResult.completed();
              } catch (BusinessException ex) {
                businessFailure.set(ex);
                return SagaStepResult.compensate(ex.error().code());
              }
            },
            ctx -> {
              QuotaSagaPayload p = fromJson(ctx.payloadJson(), QuotaSagaPayload.class);
              quotaPort.releaseQuotaBestEffort(p.tenantId(), p.invoiceApplicationId());
            }),
        new SagaDefinition.Step(
            STEP_ISSUE_INVOICE,
            2,
            ctx -> {
              QuotaSagaPayload p = fromJson(ctx.payloadJson(), QuotaSagaPayload.class);
              IssueOutcome outcome = issuer.issue(p);
              if (outcome == null || outcome.kind() == IssueOutcomeKind.UNKNOWN) {
                String detail = outcome == null ? "provider outcome UNKNOWN" : outcome.detail();
                return SagaStepResult.unknown(
                    "Invoice issue outcome UNKNOWN for app=" + p.invoiceApplicationId()
                        + "; finance quota remains reserved: " + detail);
              }
              return switch (outcome.kind()) {
                case ISSUED -> SagaStepResult.completedWithPayload(
                    toJson(p.withInvoiceNo(outcome.invoiceNo())));
                case REJECTED -> SagaStepResult.compensate(
                    outcome.detail() == null ? "INVOICE_ISSUE_REJECTED" : outcome.detail());
                case RETRYABLE_FAILURE -> SagaStepResult.retryableFailure(
                    outcome.detail() == null ? "INVOICE_ISSUE_TRANSIENT_FAILURE" : outcome.detail());
                case UNKNOWN -> SagaStepResult.unknown(outcome.detail());
              };
            },
            null),
        new SagaDefinition.Step(
            STEP_CONFIRM_QUOTA,
            3,
            ctx -> {
              QuotaSagaPayload p = fromJson(ctx.payloadJson(), QuotaSagaPayload.class);
              confirmHook.confirm(p);
              return SagaStepResult.completed();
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
      throw new IllegalStateException("Durable invoice quota saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize invoice quota saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize invoice quota saga payload", ex);
    }
  }
}
