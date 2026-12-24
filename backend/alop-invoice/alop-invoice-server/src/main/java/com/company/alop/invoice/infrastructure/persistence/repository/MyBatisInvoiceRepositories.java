package com.company.alop.invoice.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.invoice.api.enums.InvoiceStatus;
import com.company.alop.invoice.domain.application.DeliveryMode;
import com.company.alop.invoice.domain.application.InvoiceApplicationRecord;
import com.company.alop.invoice.domain.delivery.DeliveryInstruction;
import com.company.alop.invoice.domain.delivery.DeliveryInstructionStatus;
import com.company.alop.invoice.domain.invoice.Invoice;
import com.company.alop.invoice.domain.model.InvoiceErrors;
import com.company.alop.invoice.domain.redflush.RedFlushApplication;
import com.company.alop.invoice.domain.redflush.RedFlushStatus;
import com.company.alop.invoice.domain.relation.InvoiceRelation;
import com.company.alop.invoice.domain.relation.InvoiceRelationType;
import com.company.alop.invoice.domain.repository.DeliveryInstructionRepository;
import com.company.alop.invoice.domain.repository.InvoiceApplicationRepository;
import com.company.alop.invoice.domain.repository.InvoiceRelationRepository;
import com.company.alop.invoice.domain.repository.InvoiceRepository;
import com.company.alop.invoice.domain.repository.RedFlushApplicationRepository;
import com.company.alop.invoice.infrastructure.persistence.mapper.InvoiceDomainMapper;
import java.math.BigDecimal;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus XML backed, strictly tenant-isolated repository implementations for all 5
 * invoice domain repository ports, using optimistic CAS without {@code SELECT ... FOR UPDATE}.
 */
public final class MyBatisInvoiceRepositories {

  private static final String DEFAULT_PROVIDER = "DEFAULT";
  private static final String DEFAULT_INVOICE_TYPE = "NORMAL";
  private static final String BLUE_INVOICE = "BLUE";
  private static final String DELIVERY_TYPE_EMAIL = "EMAIL";
  private static final String DELIVERY_SOURCE_MANUAL_RESEND = "MANUAL_RESEND";
  private static final String DELIVERY_TEMPLATE_CODE = "INVOICE_ISSUED_EMAIL";

  private MyBatisInvoiceRepositories() {}

  public static final class Invoices implements InvoiceRepository {
    private final SqlSessionFactory sqlSessionFactory;
    private final Clock clock;

    public Invoices(SqlSessionFactory sqlSessionFactory) {
      this(sqlSessionFactory, Clock.systemUTC());
    }

    public Invoices(SqlSessionFactory sqlSessionFactory, Clock clock) {
      this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory");
      this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Optional<Invoice> findById(long tenantId, long invoiceId) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        Map<String, Object> row =
            session.getMapper(InvoiceDomainMapper.class).findInvoiceById(tenantId, invoiceId);
        return row == null ? Optional.empty() : Optional.of(toInvoice(row));
      }
    }

    @Override
    public void save(Invoice invoice) {
      Objects.requireNonNull(invoice, "invoice");
      LocalDateTime now = toUtc(clock.instant());
      LocalDateTime issuedAt = invoice.status() == InvoiceStatus.ISSUED ? now : null;
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        InvoiceDomainMapper mapper = session.getMapper(InvoiceDomainMapper.class);
        Integer currentVersion = mapper.findInvoiceVersion(invoice.tenantId(), invoice.id());
        if (currentVersion == null) {
          mapper.insertInvoice(
              invoice.id(),
              invoice.tenantId(),
              invoice.applicationNo(),
              invoice.id(),
              DEFAULT_PROVIDER,
              invoice.providerInvoiceNo(),
              DEFAULT_INVOICE_TYPE,
              BLUE_INVOICE,
              invoice.amount(),
              BigDecimal.ZERO.setScale(2),
              invoice.status().name(),
              issuedAt,
              0,
              now);
        } else {
          int updated =
              mapper.updateInvoiceCas(
                  invoice.tenantId(),
                  invoice.id(),
                  currentVersion,
                  invoice.status().name(),
                  invoice.providerInvoiceNo(),
                  issuedAt,
                  now);
          if (updated != 1) {
            session.rollback();
            throw new BusinessException(InvoiceErrors.INVALID_STATE);
          }
        }
        session.commit();
      }
    }

    public boolean save(Invoice invoice, int expectedVersion) {
      Objects.requireNonNull(invoice, "invoice");
      LocalDateTime now = toUtc(clock.instant());
      LocalDateTime issuedAt = invoice.status() == InvoiceStatus.ISSUED ? now : null;
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        InvoiceDomainMapper mapper = session.getMapper(InvoiceDomainMapper.class);
        int updated =
            mapper.updateInvoiceCas(
                invoice.tenantId(),
                invoice.id(),
                expectedVersion,
                invoice.status().name(),
                invoice.providerInvoiceNo(),
                issuedAt,
                now);
        if (updated == 1) {
          session.commit();
          return true;
        }
        if (expectedVersion != 0
            || mapper.findInvoiceVersion(invoice.tenantId(), invoice.id()) != null) {
          session.rollback();
          return false;
        }
        try {
          mapper.insertInvoice(
              invoice.id(),
              invoice.tenantId(),
              invoice.applicationNo(),
              invoice.id(),
              DEFAULT_PROVIDER,
              invoice.providerInvoiceNo(),
              DEFAULT_INVOICE_TYPE,
              BLUE_INVOICE,
              invoice.amount(),
              BigDecimal.ZERO.setScale(2),
              invoice.status().name(),
              issuedAt,
              0,
              now);
          session.commit();
          return true;
        } catch (PersistenceException ex) {
          session.rollback();
          if (isUniqueConstraintViolation(ex)) {
            return false;
          }
          throw ex;
        }
      }
    }
  }

  public static final class Applications implements InvoiceApplicationRepository {
    private final SqlSessionFactory sqlSessionFactory;

    public Applications(SqlSessionFactory sqlSessionFactory) {
      this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory");
    }

    @Override
    public Optional<InvoiceApplicationRecord> findById(long tenantId, long applicationId) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        Map<String, Object> row =
            session.getMapper(InvoiceDomainMapper.class).findApplicationById(tenantId, applicationId);
        return row == null ? Optional.empty() : Optional.of(toApplication(row));
      }
    }

    @Override
    public Optional<InvoiceApplicationRecord> findByApplicationNo(
        long tenantId, String applicationNo) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        Map<String, Object> row =
            session
                .getMapper(InvoiceDomainMapper.class)
                .findApplicationByNo(tenantId, applicationNo);
        return row == null ? Optional.empty() : Optional.of(toApplication(row));
      }
    }

    @Override
    public List<InvoiceApplicationRecord> listUnknown(int limit) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        return session
            .getMapper(InvoiceDomainMapper.class)
            .listUnknownApplications(Math.max(1, limit))
            .stream()
            .map(MyBatisInvoiceRepositories::toApplication)
            .toList();
      }
    }

    @Override
    public void save(InvoiceApplicationRecord application) {
      Objects.requireNonNull(application, "application");
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        InvoiceDomainMapper mapper = session.getMapper(InvoiceDomainMapper.class);
        Integer currentVersion =
            mapper.findApplicationVersion(application.tenantId(), application.id());
        if (currentVersion == null) {
          mapper.insertApplication(
              application.id(),
              application.tenantId(),
              application.applicationNo(),
              application.customerId(),
              application.invoiceType(),
              application.title(),
              application.requestedAmount(),
              application.deliveryMode().name(),
              application.status().name(),
              application.providerRequestNo(),
              toUtc(application.submittedAt()),
              application.version());
        } else {
          if (application.version() <= currentVersion) {
            session.rollback();
            throw new BusinessException(InvoiceErrors.INVALID_STATE);
          }
          int updated =
              mapper.updateApplicationCas(
                  application.tenantId(),
                  application.id(),
                  currentVersion,
                  application.deliveryMode().name(),
                  application.status().name(),
                  application.providerRequestNo(),
                  toUtc(application.submittedAt()));
          if (updated != 1) {
            session.rollback();
            throw new BusinessException(InvoiceErrors.INVALID_STATE);
          }
        }
        session.commit();
      }
    }

    public boolean save(InvoiceApplicationRecord application, int expectedVersion) {
      Objects.requireNonNull(application, "application");
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        InvoiceDomainMapper mapper = session.getMapper(InvoiceDomainMapper.class);
        int updated =
            mapper.updateApplicationCas(
                application.tenantId(),
                application.id(),
                expectedVersion,
                application.deliveryMode().name(),
                application.status().name(),
                application.providerRequestNo(),
                toUtc(application.submittedAt()));
        if (updated == 1) {
          session.commit();
          return true;
        }
        if (expectedVersion != 0
            || mapper.findApplicationVersion(application.tenantId(), application.id()) != null) {
          session.rollback();
          return false;
        }
        try {
          mapper.insertApplication(
              application.id(),
              application.tenantId(),
              application.applicationNo(),
              application.customerId(),
              application.invoiceType(),
              application.title(),
              application.requestedAmount(),
              application.deliveryMode().name(),
              application.status().name(),
              application.providerRequestNo(),
              toUtc(application.submittedAt()),
              application.version());
          session.commit();
          return true;
        } catch (PersistenceException ex) {
          session.rollback();
          if (isUniqueConstraintViolation(ex)) {
            return false;
          }
          throw ex;
        }
      }
    }
  }

  public static final class RedFlushes implements RedFlushApplicationRepository {
    private final SqlSessionFactory sqlSessionFactory;

    public RedFlushes(SqlSessionFactory sqlSessionFactory) {
      this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory");
    }

    @Override
    public Optional<RedFlushApplication> findById(long tenantId, long redFlushApplicationId) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        Map<String, Object> row =
            session
                .getMapper(InvoiceDomainMapper.class)
                .findRedFlushById(tenantId, redFlushApplicationId);
        return row == null ? Optional.empty() : Optional.of(toRedFlush(row));
      }
    }

    @Override
    public List<RedFlushApplication> listUnknown(int limit) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        return session
            .getMapper(InvoiceDomainMapper.class)
            .listUnknownRedFlushes(Math.max(1, limit))
            .stream()
            .map(MyBatisInvoiceRepositories::toRedFlush)
            .toList();
      }
    }

    @Override
    public void save(RedFlushApplication redFlushApplication) {
      Objects.requireNonNull(redFlushApplication, "redFlushApplication");
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        InvoiceDomainMapper mapper = session.getMapper(InvoiceDomainMapper.class);
        Map<String, Object> existing =
            mapper.findRedFlushById(redFlushApplication.tenantId(), redFlushApplication.id());
        if (existing == null) {
          mapper.insertRedFlush(
              redFlushApplication.id(),
              redFlushApplication.tenantId(),
              "RF-" + redFlushApplication.id(),
              redFlushApplication.originalInvoiceId(),
              redFlushApplication.reason(),
              BigDecimal.ZERO.setScale(2),
              redFlushApplication.status().name(),
              redFlushApplication.providerRequestNo(),
              toUtc(redFlushApplication.requestedAt()));
        } else {
          String expectedStatus = asString(existing, "status");
          int updated =
              mapper.updateRedFlushStatusCas(
                  redFlushApplication.tenantId(),
                  redFlushApplication.id(),
                  expectedStatus,
                  redFlushApplication.status().name(),
                  redFlushApplication.providerRequestNo());
          if (updated != 1) {
            session.rollback();
            throw new BusinessException(InvoiceErrors.INVALID_STATE);
          }
        }
        session.commit();
      }
    }

    public boolean saveStatusCas(
        RedFlushApplication redFlushApplication, RedFlushStatus expectedStatus) {
      Objects.requireNonNull(redFlushApplication, "redFlushApplication");
      Objects.requireNonNull(expectedStatus, "expectedStatus");
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        int updated =
            session
                .getMapper(InvoiceDomainMapper.class)
                .updateRedFlushStatusCas(
                    redFlushApplication.tenantId(),
                    redFlushApplication.id(),
                    expectedStatus.name(),
                    redFlushApplication.status().name(),
                    redFlushApplication.providerRequestNo());
        if (updated == 1) {
          session.commit();
          return true;
        }
        session.rollback();
        return false;
      }
    }
  }

  public static final class Relations implements InvoiceRelationRepository {
    private final SqlSessionFactory sqlSessionFactory;
    private final Clock clock;

    public Relations(SqlSessionFactory sqlSessionFactory) {
      this(sqlSessionFactory, Clock.systemUTC());
    }

    public Relations(SqlSessionFactory sqlSessionFactory, Clock clock) {
      this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory");
      this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public List<InvoiceRelation> findBySourceInvoiceId(long tenantId, long sourceInvoiceId) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        return session
            .getMapper(InvoiceDomainMapper.class)
            .findRelationsBySourceInvoiceId(tenantId, sourceInvoiceId)
            .stream()
            .map(row -> toRelation(row, clock.instant()))
            .toList();
      }
    }

    @Override
    public void save(InvoiceRelation relation) {
      Objects.requireNonNull(relation, "relation");
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        session
            .getMapper(InvoiceDomainMapper.class)
            .insertRelation(
                relation.id(),
                relation.tenantId(),
                relation.sourceInvoiceId(),
                relation.targetInvoiceId(),
                relation.relationType().name());
        session.commit();
      }
    }
  }

  public static final class Deliveries implements DeliveryInstructionRepository {
    private final SqlSessionFactory sqlSessionFactory;
    private final Clock clock;

    public Deliveries(SqlSessionFactory sqlSessionFactory) {
      this(sqlSessionFactory, Clock.systemUTC());
    }

    public Deliveries(SqlSessionFactory sqlSessionFactory, Clock clock) {
      this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory");
      this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Optional<DeliveryInstruction> findById(long tenantId, long instructionId) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        Map<String, Object> row =
            session
                .getMapper(InvoiceDomainMapper.class)
                .findDeliveryById(tenantId, instructionId);
        return row == null ? Optional.empty() : Optional.of(toDelivery(row));
      }
    }

    @Override
    public List<DeliveryInstruction> findByInvoiceId(long tenantId, long invoiceId) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        return session
            .getMapper(InvoiceDomainMapper.class)
            .findDeliveriesByInvoiceId(tenantId, invoiceId)
            .stream()
            .map(MyBatisInvoiceRepositories::toDelivery)
            .toList();
      }
    }

    @Override
    public void save(DeliveryInstruction instruction) {
      Objects.requireNonNull(instruction, "instruction");
      LocalDateTime now = toUtc(clock.instant());
      LocalDateTime sentAt = isSentStatus(instruction.status()) ? now : null;
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        InvoiceDomainMapper mapper = session.getMapper(InvoiceDomainMapper.class);
        Integer currentVersion =
            mapper.findDeliveryVersion(instruction.tenantId(), instruction.id());
        if (currentVersion == null) {
          mapper.insertDelivery(
              instruction.id(),
              instruction.tenantId(),
              instruction.invoiceId(),
              instruction.invoiceId(),
              DELIVERY_TYPE_EMAIL,
              DELIVERY_SOURCE_MANUAL_RESEND,
              DELIVERY_TEMPLATE_CODE,
              "",
              instruction.status().name(),
              toUtc(instruction.requestedAt()),
              0,
              now);
        } else {
          int updated =
              mapper.updateDeliveryCas(
                  instruction.tenantId(),
                  instruction.id(),
                  currentVersion,
                  instruction.status().name(),
                  sentAt,
                  now);
          if (updated != 1) {
            session.rollback();
            throw new BusinessException(InvoiceErrors.INVALID_STATE);
          }
        }
        session.commit();
      }
    }

    public boolean save(DeliveryInstruction instruction, int expectedVersion) {
      Objects.requireNonNull(instruction, "instruction");
      LocalDateTime now = toUtc(clock.instant());
      LocalDateTime sentAt = isSentStatus(instruction.status()) ? now : null;
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        InvoiceDomainMapper mapper = session.getMapper(InvoiceDomainMapper.class);
        int updated =
            mapper.updateDeliveryCas(
                instruction.tenantId(),
                instruction.id(),
                expectedVersion,
                instruction.status().name(),
                sentAt,
                now);
        if (updated == 1) {
          session.commit();
          return true;
        }
        if (expectedVersion != 0
            || mapper.findDeliveryVersion(instruction.tenantId(), instruction.id()) != null) {
          session.rollback();
          return false;
        }
        try {
          mapper.insertDelivery(
              instruction.id(),
              instruction.tenantId(),
              instruction.invoiceId(),
              instruction.invoiceId(),
              DELIVERY_TYPE_EMAIL,
              DELIVERY_SOURCE_MANUAL_RESEND,
              DELIVERY_TEMPLATE_CODE,
              "",
              instruction.status().name(),
              toUtc(instruction.requestedAt()),
              0,
              now);
          session.commit();
          return true;
        } catch (PersistenceException ex) {
          session.rollback();
          if (isUniqueConstraintViolation(ex)) {
            return false;
          }
          throw ex;
        }
      }
    }

    private static boolean isSentStatus(DeliveryInstructionStatus status) {
      return status == DeliveryInstructionStatus.SENT
          || status == DeliveryInstructionStatus.PARTIALLY_SENT;
    }
  }

  // ==================== Row mappers ====================

  private static Invoice toInvoice(Map<String, Object> row) {
    return Invoice.reconstitute(
        asLong(row, "id"),
        asLong(row, "tenant_id"),
        asString(row, "invoice_no"),
        asBigDecimal(row, "amount"),
        InvoiceStatus.valueOf(asString(row, "status")),
        asString(row, "provider_invoice_id"));
  }

  private static InvoiceApplicationRecord toApplication(Map<String, Object> row) {
    String deliveryMode = asString(row, "delivery_mode");
    return InvoiceApplicationRecord.reconstitute(
        asLong(row, "id"),
        asLong(row, "tenant_id"),
        asString(row, "application_no"),
        asLong(row, "customer_id"),
        asString(row, "invoice_type"),
        asString(row, "title"),
        asBigDecimal(row, "requested_amount"),
        deliveryMode == null ? DeliveryMode.NONE : DeliveryMode.valueOf(deliveryMode),
        List.of(),
        InvoiceStatus.valueOf(asString(row, "status")),
        asString(row, "provider_request_no"),
        asInstant(row, "submitted_at"),
        asInt(row, "version"));
  }

  private static RedFlushApplication toRedFlush(Map<String, Object> row) {
    return RedFlushApplication.reconstitute(
        asLong(row, "id"),
        asLong(row, "tenant_id"),
        asLong(row, "original_invoice_id"),
        asString(row, "reason"),
        asInstant(row, "created_at"),
        RedFlushStatus.valueOf(asString(row, "status")),
        asString(row, "provider_request_no"),
        null,
        null,
        0);
  }

  private static InvoiceRelation toRelation(Map<String, Object> row, Instant fallbackCreatedAt) {
    return new InvoiceRelation(
        asLong(row, "id"),
        asLong(row, "tenant_id"),
        asLong(row, "source_invoice_id"),
        asLong(row, "target_invoice_id"),
        InvoiceRelationType.valueOf(asString(row, "relation_type")),
        fallbackCreatedAt);
  }

  private static DeliveryInstruction toDelivery(Map<String, Object> row) {
    return DeliveryInstruction.reconstitute(
        asLong(row, "id"),
        asLong(row, "tenant_id"),
        asLong(row, "invoice_id"),
        asInstant(row, "requested_at"),
        DeliveryInstructionStatus.valueOf(asString(row, "status")));
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant asInstant(Map<String, Object> row, String key) {
    Object value = row.get(key);
    if (value == null) {
      return null;
    }
    if (value instanceof LocalDateTime ldt) {
      return ldt.toInstant(ZoneOffset.UTC);
    }
    if (value instanceof Timestamp ts) {
      return ts.toLocalDateTime().toInstant(ZoneOffset.UTC);
    }
    if (value instanceof Instant instant) {
      return instant;
    }
    throw new IllegalStateException("Unexpected timestamp type for " + key + ": " + value.getClass());
  }

  private static long asLong(Map<String, Object> row, String key) {
    Object value = row.get(key);
    if (value instanceof Number n) {
      return n.longValue();
    }
    throw new IllegalStateException("Expected numeric value for " + key + ", got: " + value);
  }

  private static int asInt(Map<String, Object> row, String key) {
    Object value = row.get(key);
    if (value instanceof Number n) {
      return n.intValue();
    }
    throw new IllegalStateException("Expected int value for " + key + ", got: " + value);
  }

  private static BigDecimal asBigDecimal(Map<String, Object> row, String key) {
    Object value = row.get(key);
    if (value instanceof BigDecimal bd) {
      return bd;
    }
    if (value instanceof Number n) {
      return BigDecimal.valueOf(n.doubleValue());
    }
    throw new IllegalStateException("Expected decimal value for " + key + ", got: " + value);
  }

  private static String asString(Map<String, Object> row, String key) {
    Object value = row.get(key);
    return value == null ? null : value.toString();
  }

  private static boolean isUniqueConstraintViolation(Throwable error) {
    Throwable current = error;
    while (current != null) {
      if (current instanceof SQLIntegrityConstraintViolationException) {
        return true;
      }
      String message = current.getMessage();
      if (message != null) {
        String lower = message.toLowerCase();
        if (lower.contains("unique") || lower.contains("duplicate")) {
          return true;
        }
      }
      current = current.getCause();
    }
    return false;
  }
}
