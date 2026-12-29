package cc.ivera.alop.crm.application.saga;

import cc.ivera.alop.crm.api.enums.LeadStatus;
import cc.ivera.alop.crm.domain.lead.Lead;
import cc.ivera.alop.crm.domain.model.CrmErrors;
import cc.ivera.alop.crm.domain.repository.LeadRepository;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Saga coordinator converting a qualified lead through {@link DurableSagaExecutor}:
 * Step 1 provisions customer/opportunity and persists IDs; Step 2 marks the lead {@code CONVERTED}.
 * Failures before Step 2 leave the lead {@code QUALIFIED}, and crash recovery resumes Step 2
 * without duplicating customer/opportunity provisioning.
 */
public class LeadConversionSagaCoordinator {

  public static final String SAGA_TYPE = "crm.lead_conversion";
  public static final String STEP_PROVISION_CUSTOMER = "provision_customer_and_opportunity";
  public static final String STEP_CONVERT_LEAD = "mark_lead_converted";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record LeadConversionPayload(
      long tenantId,
      long leadId,
      Long customerId,
      Long opportunityId) {

    LeadConversionPayload withProvisioned(long newCustomerId, Long newOpportunityId) {
      return new LeadConversionPayload(tenantId, leadId, newCustomerId, newOpportunityId);
    }
  }

  private final LeadRepository leads;
  private final CustomerConversionPort conversionPort;
  private final Clock clock;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public LeadConversionSagaCoordinator(
      LeadRepository leads,
      CustomerConversionPort conversionPort,
      Clock clock,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.leads = Objects.requireNonNull(leads, "leads must not be null");
    this.conversionPort = Objects.requireNonNull(conversionPort, "conversionPort must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public CustomerConversionPort.ConversionResult convert(long tenantId, long leadId) {
    Lead lead = leads.findLead(tenantId, leadId)
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
    if (lead.status != LeadStatus.QUALIFIED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    String sagaKey = leadConversionSagaKey(leadId);
    AtomicReference<RuntimeException> runtimeErr = new AtomicReference<>();
    SagaDefinition definition = buildDefinition(runtimeErr);
    LeadConversionPayload initial = new LeadConversionPayload(tenantId, leadId, null, null);

    SagaInstance finished = withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, sagaKey, toJson(initial)));

    if (runtimeErr.get() != null) {
      throw runtimeErr.get();
    }
    LeadConversionPayload finalPayload = fromJson(finished.payloadJson(), LeadConversionPayload.class);
    if (finalPayload.customerId() == null) {
      throw new IllegalStateException("Lead conversion saga did not yield customerId: " + finished.status());
    }
    return new CustomerConversionPort.ConversionResult(
        finalPayload.customerId(), finalPayload.opportunityId());
  }

  public Optional<SagaInstance> findSaga(long tenantId, long leadId) {
    return withConnection(conn ->
        sagaStore.findByKey(conn, tenantId, SAGA_TYPE, leadConversionSagaKey(leadId)));
  }

  public SagaDefinition recoveryDefinition() {
    return buildDefinition(new AtomicReference<>());
  }

  public static String leadConversionSagaKey(long leadId) {
    return "lead-conv:" + leadId;
  }

  private SagaDefinition buildDefinition(AtomicReference<RuntimeException> runtimeErr) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_PROVISION_CUSTOMER,
            1,
            ctx -> {
              LeadConversionPayload p = fromJson(ctx.payloadJson(), LeadConversionPayload.class);
              Lead lead = leads.findLead(p.tenantId(), p.leadId())
                  .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
              try {
                CustomerConversionPort.ConversionResult provisioned = conversionPort.provision(lead);
                if (provisioned == null || provisioned.customerId() <= 0L) {
                  return SagaStepResult.unknown("Customer provisioning returned null or invalid customerId");
                }
                return SagaStepResult.completedWithPayload(
                    toJson(p.withProvisioned(provisioned.customerId(), provisioned.opportunityId())));
              } catch (BusinessException ex) {
                runtimeErr.set(ex);
                return SagaStepResult.compensate(ex.error().code());
              } catch (RuntimeException ex) {
                runtimeErr.set(ex);
                return SagaStepResult.retryableFailure(ex.getMessage());
              }
            },
            null),
        new SagaDefinition.Step(
            STEP_CONVERT_LEAD,
            2,
            ctx -> {
              LeadConversionPayload p = fromJson(ctx.payloadJson(), LeadConversionPayload.class);
              Lead lead = leads.findLead(p.tenantId(), p.leadId())
                  .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
              if (lead.status == LeadStatus.CONVERTED) {
                return SagaStepResult.completed();
              }
              try {
                Instant now = clock.instant();
                lead.convert(now);
                leads.save(lead);
                return SagaStepResult.completed();
              } catch (BusinessException ex) {
                runtimeErr.set(ex);
                return SagaStepResult.compensate(ex.error().code());
              } catch (RuntimeException ex) {
                runtimeErr.set(ex);
                return SagaStepResult.retryableFailure(ex.getMessage());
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
      throw new IllegalStateException("Durable lead conversion saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize lead conversion saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize lead conversion saga payload", ex);
    }
  }
}
