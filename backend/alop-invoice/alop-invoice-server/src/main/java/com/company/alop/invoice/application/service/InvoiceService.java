package com.company.alop.invoice.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.invoice.infrastructure.persistence.mapper.InvoiceMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS MyBatis-Plus + XML Invoice service (INV-001: application -> blue invoice -> red-flush).
 */
public class InvoiceService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcAuditLogWriter auditLogWriter;

  public static final ErrorDefinition INVOICE_NOT_FOUND =
      new ErrorDefinition("INVOICE_RESOURCE_NOT_FOUND", 404, false, "Invoice resource not found");

  public record EmailRecipientCmd(String type, String email, String displayName) {}

  public record DeliveryInstructionView(
      long instructionId, long tenantId, long invoiceId, long applicationId,
      String deliveryType, String source, String templateCode,
      String status, Instant requestedAt, Instant sentAt, int version) {}

  public record DeliveryInstructionDetail(
      DeliveryInstructionView instruction, String invoiceNo, Long pdfFileId, Long ofdFileId,
      List<EmailRecipientCmd> recipients) {}

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(26);

  public InvoiceService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public InvoiceService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public InvoiceService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(InvoiceMapper.class),
        List.of("mapper/InvoiceMapper.xml")), idGenerator, clock, auditLogWriter);
  }

  public InvoiceService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.auditLogWriter = auditLogWriter;
  }

  public long createApplication(
      long tenantId, String applicationNo, long customerId, String invoiceType,
      String title, BigDecimal requestedAmount) throws SQLException {
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(InvoiceMapper.class).insertApplication(
          id, tenantId, applicationNo, customerId, invoiceType, title, requestedAmount);
    }
    return id;
  }

  public long issueBlueInvoice(
      long tenantId, long applicationId, int expectedAppVersion,
      String invoiceNo, String provider, String invoiceType, BigDecimal amount, BigDecimal taxAmount)
      throws SQLException {
    long invoiceId = idGenerator.getAsLong();
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      try {
        if (mapper.issueApplicationCas(tenantId, applicationId, expectedAppVersion) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.insertBlueInvoice(invoiceId, tenantId, invoiceNo, applicationId, provider, invoiceType, amount, taxAmount, nowUtc);
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, 0L, "INVOICE", invoiceId, "INVOICE_ISSUED",
              null,
              "{\"invoiceNo\":\"" + safeJson(invoiceNo) + "\",\"applicationId\":" + applicationId
                  + ",\"amount\":\"" + amount.toPlainString() + "\",\"taxAmount\":\"" + taxAmount.toPlainString() + "\"}",
              null, null, now));
        }
        session.commit();
        return invoiceId;
      } catch (SQLException | RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public long redFlushInvoice(long tenantId, long originalInvoiceId, int expectedVersion, String redInvoiceNo)
      throws SQLException {
    long redId = idGenerator.getAsLong();
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      try {
        if (mapper.redFlushInvoiceCas(tenantId, originalInvoiceId, expectedVersion, nowUtc) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.insertInvoiceRelation(idGenerator.getAsLong(), tenantId, originalInvoiceId, redId);
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, 0L, "INVOICE", originalInvoiceId, "INVOICE_RED_FLUSHED",
              "{\"status\":\"ISSUED\",\"version\":" + expectedVersion + "}",
              "{\"status\":\"RED_FLUSHED\",\"redInvoiceId\":" + redId
                  + ",\"redInvoiceNo\":\"" + safeJson(redInvoiceNo) + "\"}",
              null, null, now));
        }
        session.commit();
        return redId;
      } catch (SQLException | RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public String findInvoiceStatus(long tenantId, long invoiceId) throws SQLException {
    ScopeFilter scope = resolveScope(tenantId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InvoiceMapper.class)
          .findInvoiceStatusScoped(tenantId, invoiceId, scope.mode(), scope.userId());
    }
  }

  public Map<String, Object> submitApplication(long tenantId, long applicationId, long operatorId, Integer expectedVersion)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      Map<String, Object> row = mapper.findApplicationStatusAndVersion(tenantId, applicationId);
      if (row == null) {
        throw new BusinessException(INVOICE_NOT_FOUND);
      }
      String status = (String) col(row, "status");
      int version = ((Number) col(row, "version")).intValue();
      if ("SUBMITTED".equals(status)) {
        return Map.of("applicationId", applicationId, "status", "SUBMITTED", "version", version);
      }
      if (!"DRAFT".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      int matchVersion = expectedVersion != null ? expectedVersion : version;
      if (mapper.submitApplicationCas(tenantId, applicationId, operatorId, matchVersion, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return Map.of("applicationId", applicationId, "status", "SUBMITTED", "version", matchVersion + 1);
    }
  }

  public DeliveryInstructionView createEmailDelivery(
      long tenantId, long invoiceId, List<EmailRecipientCmd> recipients,
      String templateCode, Long parentInstructionId, long requestedBy) throws SQLException {
    if (recipients == null || recipients.isEmpty()) {
      throw new IllegalArgumentException("recipients must not be empty");
    }
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    long instructionId = idGenerator.getAsLong();
    String resolvedTemplate = (templateCode == null || templateCode.isBlank()) ? "INVOICE_EMAIL_DEFAULT" : templateCode.trim();
    String recipientHash = sha256Hex(recipients.stream()
        .map(r -> (r.type() == null ? "TO" : r.type().trim().toUpperCase(Locale.ROOT)) + ":" + r.email().trim().toLowerCase(Locale.ROOT))
        .sorted()
        .collect(Collectors.joining(",")));
    ScopeFilter scope = resolveScope(tenantId);

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      try {
        Map<String, Object> inv = mapper.findInvoiceAppAndNoScoped(tenantId, invoiceId, scope.mode(), scope.userId());
        if (inv == null) {
          throw new BusinessException(INVOICE_NOT_FOUND);
        }
        long applicationId = ((Number) col(inv, "application_id")).longValue();
        String invoiceNo = (String) col(inv, "invoice_no");
        String deliveryType = parentInstructionId != null ? "MANUAL_RESEND" : "MANUAL_SEND";
        mapper.insertDeliveryInstruction(
            instructionId, tenantId, invoiceId, applicationId, deliveryType,
            parentInstructionId, resolvedTemplate, "Invoice " + invoiceNo, recipientHash, requestedBy, nowUtc);
        for (EmailRecipientCmd rec : recipients) {
          String cleanEmail = rec.email().trim();
          mapper.insertDeliveryRecipient(
              idGenerator.getAsLong(), tenantId, instructionId,
              rec.type() == null ? "TO" : rec.type().trim().toUpperCase(Locale.ROOT),
              cleanEmail, sha256Hex(cleanEmail.toLowerCase(Locale.ROOT)), rec.displayName(), nowUtc);
        }
        session.commit();
        return new DeliveryInstructionView(
            instructionId, tenantId, invoiceId, applicationId, deliveryType,
            "ADMIN_CONSOLE", resolvedTemplate, "PENDING", now, null, 0);
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public List<DeliveryInstructionView> listEmailDeliveries(long tenantId, long invoiceId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InvoiceMapper.class).listEmailDeliveries(tenantId, invoiceId).stream()
          .map(InvoiceService::mapDeliveryView)
          .toList();
    }
  }

  public DeliveryInstructionDetail getDeliveryInstruction(long tenantId, long instructionId) throws SQLException {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      Map<String, Object> row = mapper.findDeliveryInstructionDetail(tenantId, instructionId);
      if (row == null) {
        throw new BusinessException(INVOICE_NOT_FOUND);
      }
      long resolvedTenantId = ((Number) col(row, "tenant_id")).longValue();
      DeliveryInstructionView view = mapDeliveryView(row);
      String invoiceNo = (String) col(row, "invoice_no");
      Object pId = col(row, "pdf_file_id");
      Object oId = col(row, "ofd_file_id");
      List<EmailRecipientCmd> recipients = mapper.listDeliveryRecipients(resolvedTenantId, instructionId).stream()
          .map(r -> new EmailRecipientCmd(
              (String) col(r, "recipient_type"),
              (String) col(r, "email_ciphertext"),
              (String) col(r, "display_name")))
          .toList();
      return new DeliveryInstructionDetail(
          view, invoiceNo,
          pId == null ? null : ((Number) pId).longValue(),
          oId == null ? null : ((Number) oId).longValue(),
          recipients);
    }
  }

  /** Reconciles {@code UNKNOWN} invoice issue applications outside DB TX; never fabricates {@code ISSUED}. */
  public int reconcileUnknownInvoices(InvoiceProviderQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<Map<String, Object>> rows;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      rows = session.getMapper(InvoiceMapper.class).listUnknownApplications(limit);
    }
    int resolved = 0;
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    for (Map<String, Object> r : rows) {
      long tenantId = ((Number) col(r, "tenant_id")).longValue();
      long appId = ((Number) col(r, "id")).longValue();
      String invoiceType = (String) col(r, "invoice_type");
      BigDecimal requestedAmount = toBigDecimal(col(r, "requested_amount"));
      String reqNo = (String) col(r, "provider_request_no");
      int version = ((Number) col(r, "version")).intValue();
      InvoiceProviderQueryPort.InvoiceQueryOutcome outcome = port.queryInvoiceIssue(tenantId, reqNo);
      if (outcome == null || outcome.status() == null) {
        continue;
      }
      String norm = outcome.status().trim().toUpperCase(Locale.ROOT);
      if (!"ISSUED".equals(norm) && !"FAILED".equals(norm) && !"REJECTED".equals(norm)) {
        continue;
      }
      if ("ISSUED".equals(norm) && (outcome.invoiceNo() == null || outcome.invoiceNo().isBlank())) {
        continue;
      }
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
        try {
          int updated = mapper.resolveUnknownApplicationCas(tenantId, appId, norm, version);
          if (updated == 1) {
            if ("ISSUED".equals(norm)) {
              long invoiceId = idGenerator.getAsLong();
              BigDecimal amt = outcome.amount() != null ? outcome.amount() : requestedAmount;
              BigDecimal taxAmt = outcome.taxAmount() != null ? outcome.taxAmount() : BigDecimal.ZERO;
              String provider = (outcome.provider() == null || outcome.provider().isBlank()) ? "UNKNOWN" : outcome.provider().trim();
              mapper.insertBlueInvoice(invoiceId, tenantId, outcome.invoiceNo().trim(), appId, provider, invoiceType, amt, taxAmt, nowUtc);
              if (auditLogWriter != null) {
                auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
                    tenantId, 0L, "INVOICE", invoiceId, "INVOICE_ISSUED_RECONCILED",
                    "{\"appStatus\":\"UNKNOWN\"}",
                    "{\"invoiceNo\":\"" + safeJson(outcome.invoiceNo().trim()) + "\",\"applicationId\":" + appId + "}",
                    null, null, now));
              }
            } else if (auditLogWriter != null) {
              auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
                  tenantId, 0L, "INVOICE_APP", appId, "INVOICE_APP_" + norm,
                  "{\"status\":\"UNKNOWN\"}", "{\"status\":\"" + norm + "\"}", null, null, now));
            }
            session.commit();
            resolved++;
          } else {
            session.rollback();
          }
        } catch (SQLException | RuntimeException | Error ex) {
          session.rollback();
          throw ex;
        }
      }
    }
    return resolved;
  }

  /** Reconciles {@code UNKNOWN} red-flush applications outside DB TX via conditional CAS. */
  public int reconcileUnknownRedFlushes(InvoiceProviderQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<Map<String, Object>> rows;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      rows = session.getMapper(InvoiceMapper.class).listUnknownRedFlushApplications(limit);
    }
    int resolved = 0;
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    for (Map<String, Object> r : rows) {
      long tenantId = ((Number) col(r, "tenant_id")).longValue();
      long redAppId = ((Number) col(r, "id")).longValue();
      long originalInvoiceId = ((Number) col(r, "original_invoice_id")).longValue();
      String reqNo = (String) col(r, "provider_request_no");
      InvoiceProviderQueryPort.InvoiceQueryOutcome outcome = port.queryRedFlush(tenantId, reqNo);
      if (outcome == null || outcome.status() == null) {
        continue;
      }
      String norm = outcome.status().trim().toUpperCase(Locale.ROOT);
      boolean succeeded = "SUCCEEDED".equals(norm) || "ISSUED".equals(norm) || "RED_FLUSHED".equals(norm);
      if (!succeeded && !"FAILED".equals(norm) && !"REJECTED".equals(norm)) {
        continue;
      }
      String targetStatus = succeeded ? "SUCCEEDED" : norm;
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
        try {
          int updated = mapper.resolveUnknownRedFlushApplicationCas(tenantId, redAppId, targetStatus);
          if (updated == 1) {
            if (succeeded) {
              long redId = idGenerator.getAsLong();
              mapper.redFlushInvoiceWithoutVersion(tenantId, originalInvoiceId, nowUtc);
              mapper.insertInvoiceRelation(idGenerator.getAsLong(), tenantId, originalInvoiceId, redId);
              if (auditLogWriter != null) {
                auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
                    tenantId, 0L, "INVOICE", originalInvoiceId, "INVOICE_RED_FLUSH_RECONCILED",
                    "{\"redAppStatus\":\"UNKNOWN\"}",
                    "{\"redAppId\":" + redAppId + ",\"redInvoiceId\":" + redId + ",\"status\":\"RED_FLUSHED\"}",
                    null, null, now));
              }
            } else if (auditLogWriter != null) {
              auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
                  tenantId, 0L, "INVOICE_RED_APP", redAppId, "INVOICE_RED_APP_" + norm,
                  "{\"status\":\"UNKNOWN\"}", "{\"status\":\"" + norm + "\"}", null, null, now));
            }
            session.commit();
            resolved++;
          } else {
            session.rollback();
          }
        } catch (SQLException | RuntimeException | Error ex) {
          session.rollback();
          throw ex;
        }
      }
    }
    return resolved;
  }

  public List<Map<String, Object>> listCustomerInvoices(long tenantId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InvoiceMapper.class).listCustomerInvoices(tenantId, customerId);
    }
  }

  private record ScopeFilter(String mode, Long userId) {}

  private static ScopeFilter resolveScope(long tenantId) {
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds == null || ds.tenantId() != tenantId) {
      return new ScopeFilter("ALL", null);
    }
    return switch (ds.scopeType()) {
      case ALL -> new ScopeFilter("ALL", null);
      case SELF -> new ScopeFilter("SELF", ds.userId());
      case ORG_ONLY, ORG_AND_SUB, TEAM -> new ScopeFilter("DENY", null);
    };
  }

  private static DeliveryInstructionView mapDeliveryView(Map<String, Object> r) {
    return new DeliveryInstructionView(
        ((Number) col(r, "id")).longValue(),
        ((Number) col(r, "tenant_id")).longValue(),
        ((Number) col(r, "invoice_id")).longValue(),
        ((Number) col(r, "application_id")).longValue(),
        (String) col(r, "delivery_type"),
        (String) col(r, "source"),
        (String) col(r, "template_code"),
        (String) col(r, "status"),
        toInstant(col(r, "requested_at")),
        toInstantNullable(col(r, "sent_at")),
        ((Number) col(r, "version")).intValue());
  }

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(Object val) {
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    throw new IllegalStateException("Unexpected temporal value: " + val);
  }

  private static Instant toInstantNullable(Object val) {
    return val == null ? null : toInstant(val);
  }

  private static BigDecimal toBigDecimal(Object val) {
    if (val instanceof BigDecimal bd) return bd;
    return val == null ? BigDecimal.ZERO : new BigDecimal(val.toString());
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }

  private static String sha256Hex(String input) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
