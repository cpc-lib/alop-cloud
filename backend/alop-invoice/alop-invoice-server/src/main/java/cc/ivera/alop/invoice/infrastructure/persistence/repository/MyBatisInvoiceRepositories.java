package cc.ivera.alop.invoice.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.invoice.api.enums.InvoiceStatus;
import cc.ivera.alop.invoice.domain.application.DeliveryMode;
import cc.ivera.alop.invoice.domain.application.InvoiceApplicationRecord;
import cc.ivera.alop.invoice.domain.delivery.DeliveryInstruction;
import cc.ivera.alop.invoice.domain.delivery.DeliveryInstructionStatus;
import cc.ivera.alop.invoice.domain.invoice.Invoice;
import cc.ivera.alop.invoice.domain.model.InvoiceErrors;
import cc.ivera.alop.invoice.domain.redflush.RedFlushApplication;
import cc.ivera.alop.invoice.domain.redflush.RedFlushStatus;
import cc.ivera.alop.invoice.domain.relation.InvoiceRelation;
import cc.ivera.alop.invoice.domain.relation.InvoiceRelationType;
import cc.ivera.alop.invoice.domain.repository.DeliveryInstructionRepository;
import cc.ivera.alop.invoice.domain.repository.InvoiceApplicationRepository;
import cc.ivera.alop.invoice.domain.repository.InvoiceRelationRepository;
import cc.ivera.alop.invoice.domain.repository.InvoiceRepository;
import cc.ivera.alop.invoice.domain.repository.RedFlushApplicationRepository;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.DeliveryInstructionRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceApplicationRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceRelationRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.RedFlushApplicationRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.mapper.InvoiceDomainMapper;
import java.math.BigDecimal;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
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
        InvoiceRowEntity row =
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
        int expectedVersion = invoice.persistedVersion();
        if (expectedVersion < 0) {
          Integer existingVersion = mapper.findInvoiceVersion(invoice.tenantId(), invoice.id());
          if (existingVersion == null) {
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
            invoice.markPersisted(0);
            return;
          }
          expectedVersion = existingVersion;
        }
        int updated =
            mapper.updateInvoiceCas(
                invoice.tenantId(),
                invoice.id(),
                expectedVersion,
                invoice.status().name(),
                invoice.providerInvoiceNo(),
                issuedAt,
                now);
        if (updated != 1) {
          session.rollback();
          throw new BusinessException(InvoiceErrors.INVALID_STATE);
        }
        session.commit();
        invoice.markPersisted(expectedVersion + 1);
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
        InvoiceApplicationRowEntity row =
            session.getMapper(InvoiceDomainMapper.class).findApplicationById(tenantId, applicationId);
        return row == null ? Optional.empty() : Optional.of(toApplication(row));
      }
    }

    @Override
    public Optional<InvoiceApplicationRecord> findByApplicationNo(
        long tenantId, String applicationNo) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        InvoiceApplicationRowEntity row =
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
        RedFlushApplicationRowEntity row =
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
        RedFlushStatus expectedStatus = redFlushApplication.persistedStatus();
        if (expectedStatus == null) {
          RedFlushApplicationRowEntity existing =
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
            session.commit();
            redFlushApplication.markPersisted(redFlushApplication.status());
            return;
          }
          expectedStatus = RedFlushStatus.valueOf(existing.getStatus());
        }
        int updated =
            mapper.updateRedFlushStatusCas(
                redFlushApplication.tenantId(),
                redFlushApplication.id(),
                expectedStatus.name(),
                redFlushApplication.status().name(),
                redFlushApplication.providerRequestNo());
        if (updated != 1) {
          session.rollback();
          throw new BusinessException(InvoiceErrors.INVALID_STATE);
        }
        session.commit();
        redFlushApplication.markPersisted(redFlushApplication.status());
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
        DeliveryInstructionRowEntity row =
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
        int expectedVersion = instruction.persistedVersion();
        if (expectedVersion < 0) {
          Integer existingVersion =
              mapper.findDeliveryVersion(instruction.tenantId(), instruction.id());
          if (existingVersion == null) {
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
            instruction.markPersisted(0);
            return;
          }
          expectedVersion = existingVersion;
        }
        int updated =
            mapper.updateDeliveryCas(
                instruction.tenantId(),
                instruction.id(),
                expectedVersion,
                instruction.status().name(),
                sentAt,
                now);
        if (updated != 1) {
          session.rollback();
          throw new BusinessException(InvoiceErrors.INVALID_STATE);
        }
        session.commit();
        instruction.markPersisted(expectedVersion + 1);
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

  private static Invoice toInvoice(InvoiceRowEntity row) {
    return Invoice.reconstitute(
        row.getId(),
        row.getTenantId(),
        row.getInvoiceNo(),
        row.getAmount(),
        InvoiceStatus.valueOf(row.getStatus()),
        row.getProviderInvoiceId(),
        row.getVersion() == null ? 0 : row.getVersion());
  }

  private static InvoiceApplicationRecord toApplication(InvoiceApplicationRowEntity row) {
    String deliveryMode = row.getDeliveryMode();
    return InvoiceApplicationRecord.reconstitute(
        row.getId(),
        row.getTenantId(),
        row.getApplicationNo(),
        row.getCustomerId(),
        row.getInvoiceType(),
        row.getTitle(),
        row.getRequestedAmount(),
        deliveryMode == null ? DeliveryMode.NONE : DeliveryMode.valueOf(deliveryMode),
        List.of(),
        InvoiceStatus.valueOf(row.getStatus()),
        row.getProviderRequestNo(),
        toInstant(row.getSubmittedAt()),
        row.getVersion() == null ? 0 : row.getVersion());
  }

  private static RedFlushApplication toRedFlush(RedFlushApplicationRowEntity row) {
    return RedFlushApplication.reconstitute(
        row.getId(),
        row.getTenantId(),
        row.getOriginalInvoiceId(),
        row.getReason(),
        toInstant(row.getCreatedAt()),
        RedFlushStatus.valueOf(row.getStatus()),
        row.getProviderRequestNo(),
        null,
        null,
        0);
  }

  private static InvoiceRelation toRelation(InvoiceRelationRowEntity row, Instant fallbackCreatedAt) {
    return new InvoiceRelation(
        row.getId(),
        row.getTenantId(),
        row.getSourceInvoiceId(),
        row.getTargetInvoiceId(),
        InvoiceRelationType.valueOf(row.getRelationType()),
        fallbackCreatedAt);
  }

  private static DeliveryInstruction toDelivery(DeliveryInstructionRowEntity row) {
    return DeliveryInstruction.reconstitute(
        row.getId(),
        row.getTenantId(),
        row.getInvoiceId(),
        toInstant(row.getRequestedAt()),
        DeliveryInstructionStatus.valueOf(row.getStatus()),
        row.getVersion() == null ? 0 : row.getVersion());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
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
