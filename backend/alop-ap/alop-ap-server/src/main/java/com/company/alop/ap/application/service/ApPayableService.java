package com.company.alop.ap.application.service;

import com.company.alop.ap.infrastructure.persistence.mapper.ApMapper;
import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS MyBatis-Plus + XML AP Payable service enforcing AP-001
 * (payout cannot exceed payable).
 */
public class ApPayableService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcAuditLogWriter auditLogWriter;

  public static final ErrorDefinition AP_NOT_FOUND =
      new ErrorDefinition("AP_RESOURCE_NOT_FOUND", 404, false, "AP resource not found");

  public record SupplierView(
      long id, long tenantId, String supplierNo, String supplierName, String supplierType,
      String taxNo, String bankName, String status, int version) {}

  public record PayableView(
      long id, long tenantId, String payableNo, long supplierId, String sourceType, long sourceId,
      String currency, BigDecimal payableAmount, BigDecimal paidAmount, BigDecimal outstandingAmount,
      LocalDate dueDate, String status, int version) {}

  public record PaymentRequestItemCmd(long payableId, BigDecimal amount) {}

  public record PaymentRequestView(
      long id, long tenantId, String requestNo, long supplierId,
      String currency, BigDecimal requestedAmount, String status, int version) {}

  public record PayoutOrderView(
      String payoutNo, long paymentRequestId, long supplierId,
      String currency, BigDecimal amount, String status, Instant succeededAt) {}

  public ApPayableService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public ApPayableService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(ApMapper.class),
        List.of("mapper/ApMapper.xml")), idGenerator, clock, auditLogWriter);
  }

  public ApPayableService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.auditLogWriter = auditLogWriter;
  }

  public long createPayable(
      long tenantId, String payableNo, long supplierId, String sourceType, long sourceId,
      String currency, BigDecimal amount, LocalDate dueDate) throws SQLException {
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(ApMapper.class).insertPayable(
          id, tenantId, payableNo, supplierId, sourceType, sourceId, currency, amount, dueDate, toUtc(clock.instant()));
    }
    return id;
  }

  public void recordPayout(long tenantId, long payableId, int expectedVersion, BigDecimal payoutAmount)
      throws SQLException {
    if (payoutAmount == null || payoutAmount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    Instant now = clock.instant();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      try {
        if (session.getMapper(ApMapper.class)
            .recordPayoutCas(tenantId, payableId, expectedVersion, payoutAmount, toUtc(now)) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, null, "AP_PAYABLE", payableId, "PAYOUT",
              "{\"version\":" + expectedVersion + "}",
              "{\"payoutAmount\":\"" + payoutAmount.toPlainString() + "\",\"version\":" + (expectedVersion + 1) + "}",
              "payable payout recorded", null, now));
        }
        session.commit();
      } catch (SQLException | RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public BigDecimal findOutstanding(long tenantId, long payableId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(ApMapper.class).findOutstanding(tenantId, payableId);
    }
  }

  public List<SupplierView> listSuppliers(long tenantId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(ApMapper.class).listSuppliers(tenantId).stream()
          .map(r -> new SupplierView(
              ((Number) col(r, "id")).longValue(),
              ((Number) col(r, "tenant_id")).longValue(),
              (String) col(r, "supplier_no"),
              (String) col(r, "supplier_name"),
              (String) col(r, "supplier_type"),
              (String) col(r, "tax_no"),
              (String) col(r, "bank_name"),
              (String) col(r, "status"),
              ((Number) col(r, "version")).intValue()))
          .toList();
    }
  }

  public SupplierView createSupplier(
      long tenantId, String supplierNo, String supplierName, String supplierType,
      String taxNo, String bankName, String bankAccountToken) throws SQLException {
    if (supplierName == null || supplierName.isBlank() || supplierType == null || supplierType.isBlank()) {
      throw new IllegalArgumentException("supplierName and supplierType must not be blank");
    }
    long id = idGenerator.getAsLong();
    String resolvedNo = (supplierNo == null || supplierNo.isBlank()) ? "SUP-" + id : supplierNo.trim();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(ApMapper.class).insertSupplier(
          id, tenantId, resolvedNo, supplierName.trim(), supplierType.trim(),
          taxNo, bankName, bankAccountToken, toUtc(clock.instant()));
    }
    return new SupplierView(id, tenantId, resolvedNo, supplierName.trim(), supplierType.trim(),
        taxNo, bankName, "ACTIVE", 0);
  }

  public List<PayableView> listPayables(long tenantId, Long supplierId, String status) throws SQLException {
    String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(ApMapper.class).listPayables(tenantId, supplierId, cleanStatus).stream()
          .map(r -> new PayableView(
              ((Number) col(r, "id")).longValue(),
              ((Number) col(r, "tenant_id")).longValue(),
              (String) col(r, "payable_no"),
              ((Number) col(r, "supplier_id")).longValue(),
              (String) col(r, "source_type"),
              ((Number) col(r, "source_id")).longValue(),
              (String) col(r, "currency"),
              toBigDecimal(col(r, "payable_amount")),
              toBigDecimal(col(r, "paid_amount")),
              toBigDecimal(col(r, "outstanding_amount")),
              toLocalDate(col(r, "due_date")),
              (String) col(r, "status"),
              ((Number) col(r, "version")).intValue()))
          .toList();
    }
  }

  public PaymentRequestView createPaymentRequest(
      long tenantId, String currency, List<PaymentRequestItemCmd> items) throws SQLException {
    if (currency == null || currency.isBlank() || items == null || items.isEmpty()) {
      throw new IllegalArgumentException("currency and items must not be empty");
    }
    String resolvedCurrency = currency.trim().toUpperCase(Locale.ROOT);
    LocalDateTime now = toUtc(clock.instant());
    long requestId = idGenerator.getAsLong();
    String requestNo = "APR-" + requestId;

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ApMapper mapper = session.getMapper(ApMapper.class);
      try {
        Long supplierId = null;
        BigDecimal total = BigDecimal.ZERO;
        for (PaymentRequestItemCmd item : items) {
          if (item.amount() == null || item.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("payment item amount must be positive");
          }
          Map<String, Object> row = mapper.findPayableSupplierAndOutstanding(tenantId, item.payableId());
          if (row == null) {
            throw new BusinessException(AP_NOT_FOUND);
          }
          long rowSupplier = ((Number) col(row, "supplier_id")).longValue();
          if (supplierId == null) {
            supplierId = rowSupplier;
          } else if (supplierId != rowSupplier) {
            throw new IllegalArgumentException("All payables in a payment request must share the same supplier");
          }
          if (toBigDecimal(col(row, "outstanding_amount")).compareTo(item.amount()) < 0) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          total = total.add(item.amount());
        }
        mapper.insertPaymentRequest(requestId, tenantId, requestNo, supplierId, resolvedCurrency, total, now);
        for (PaymentRequestItemCmd item : items) {
          mapper.insertPaymentRequestItem(idGenerator.getAsLong(), tenantId, requestId, item.payableId(), item.amount());
        }
        session.commit();
        return new PaymentRequestView(requestId, tenantId, requestNo, supplierId, resolvedCurrency, total, "SUBMITTED", 0);
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public PayoutOrderView executePaymentRequest(long tenantId, long paymentRequestId) throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      ApMapper mapper = session.getMapper(ApMapper.class);
      try {
        Map<String, Object> row = mapper.findPaymentRequest(tenantId, paymentRequestId);
        if (row == null) {
          throw new BusinessException(AP_NOT_FOUND);
        }
        long supplierId = ((Number) col(row, "supplier_id")).longValue();
        String currency = (String) col(row, "currency");
        BigDecimal requestedAmount = toBigDecimal(col(row, "requested_amount"));
        String status = (String) col(row, "status");
        int version = ((Number) col(row, "version")).intValue();

        if ("EXECUTED".equals(status)) {
          session.rollback();
          return new PayoutOrderView(
              "PAYOUT-" + paymentRequestId, paymentRequestId, supplierId, currency, requestedAmount, "SUCCESS", now);
        }
        if (!"SUBMITTED".equals(status) && !"APPROVED".equals(status)) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (mapper.executePaymentRequestCas(tenantId, paymentRequestId, version, nowUtc) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        for (Map<String, Object> itemRow : mapper.listPaymentRequestItems(tenantId, paymentRequestId)) {
          long payableId = ((Number) col(itemRow, "payable_id")).longValue();
          BigDecimal amount = toBigDecimal(col(itemRow, "amount"));
          Integer payableVersion = mapper.findPayableVersion(tenantId, payableId);
          if (payableVersion == null) {
            throw new BusinessException(AP_NOT_FOUND);
          }
          if (mapper.recordPayoutCas(tenantId, payableId, payableVersion, amount, nowUtc) != 1) {
            session.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
              tenantId, null, "AP_PAYMENT_REQUEST", paymentRequestId, "EXECUTE",
              "{\"status\":\"" + status + "\",\"version\":" + version + "}",
              "{\"status\":\"EXECUTED\",\"amount\":\"" + requestedAmount.toPlainString()
                  + "\",\"currency\":\"" + currency + "\",\"version\":" + (version + 1) + "}",
              "payment request executed", null, now));
        }
        session.commit();
        return new PayoutOrderView(
            "PAYOUT-" + paymentRequestId, paymentRequestId, supplierId, currency, requestedAmount, "SUCCESS", now);
      } catch (SQLException | RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  /** Reconciles {@code UNKNOWN} AP payment requests outside DB TX; never blind-retries or fabricates {@code EXECUTED}. */
  public int reconcileUnknownPayouts(ApPayoutQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<Map<String, Object>> rows;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      rows = session.getMapper(ApMapper.class).listUnknownPaymentRequests(limit);
    }
    int resolved = 0;
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    for (Map<String, Object> r : rows) {
      long tenantId = ((Number) col(r, "tenant_id")).longValue();
      long reqId = ((Number) col(r, "id")).longValue();
      String reqNo = (String) col(r, "request_no");
      int version = ((Number) col(r, "version")).intValue();
      ApPayoutQueryPort.PayoutQueryOutcome outcome = port.queryPayout(tenantId, reqNo);
      if (outcome == null || outcome.status() == null) {
        continue;
      }
      String norm = outcome.status().trim().toUpperCase(Locale.ROOT);
      boolean succeeded = "EXECUTED".equals(norm) || "SUCCEEDED".equals(norm);
      if (!succeeded && !"FAILED".equals(norm) && !"REJECTED".equals(norm)) {
        continue;
      }
      String targetStatus = succeeded ? "EXECUTED" : norm;
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        ApMapper mapper = session.getMapper(ApMapper.class);
        try {
          int updated = mapper.resolveUnknownPaymentRequestCas(tenantId, reqId, targetStatus, version, nowUtc);
          if (updated == 1 && succeeded) {
            for (Map<String, Object> itemRow : mapper.listPaymentRequestItems(tenantId, reqId)) {
              long payableId = ((Number) col(itemRow, "payable_id")).longValue();
              BigDecimal amount = toBigDecimal(col(itemRow, "amount"));
              if (mapper.recordPayoutWithoutVersion(tenantId, payableId, amount, nowUtc) != 1) {
                throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
              }
            }
          }
          if (updated == 1) {
            if (auditLogWriter != null) {
              auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
                  tenantId, null, "AP_PAYMENT_REQUEST", reqId, "RECONCILE_UNKNOWN",
                  "{\"status\":\"UNKNOWN\",\"version\":" + version + "}",
                  "{\"status\":\"" + targetStatus + "\",\"version\":" + (version + 1) + "}",
                  "unknown payout reconciled via provider query", null, now));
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

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static LocalDate toLocalDate(Object val) {
    if (val instanceof LocalDate ld) return ld;
    if (val instanceof Date d) return d.toLocalDate();
    return LocalDate.parse(val.toString());
  }

  private static BigDecimal toBigDecimal(Object val) {
    if (val instanceof BigDecimal bd) return bd;
    return val == null ? BigDecimal.ZERO : new BigDecimal(val.toString());
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
