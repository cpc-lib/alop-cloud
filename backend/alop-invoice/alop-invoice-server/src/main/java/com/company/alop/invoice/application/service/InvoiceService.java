package com.company.alop.invoice.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeSqlBuilder;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS Invoice service (INV-001: application -> blue invoice -> red-flush relation).
 */
public class InvoiceService {

  private final DataSource dataSource;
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

  public InvoiceService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public InvoiceService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.auditLogWriter = auditLogWriter;
  }

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(26);

  public InvoiceService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public long createApplication(
      long tenantId, String applicationNo, long customerId, String invoiceType,
      String title, BigDecimal requestedAmount) throws SQLException {
    long id = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO invoice_application (id, tenant_id, application_no, customer_id, invoice_type, "
                 + "title, requested_amount, status, version) VALUES (?, ?, ?, ?, ?, ?, ?, 'SUBMITTED', 0)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, applicationNo);
      ps.setLong(4, customerId);
      ps.setString(5, invoiceType);
      ps.setString(6, title);
      ps.setBigDecimal(7, requestedAmount);
      ps.executeUpdate();
    }
    return id;
  }

  public long issueBlueInvoice(
      long tenantId, long applicationId, int expectedAppVersion,
      String invoiceNo, String provider, String invoiceType, BigDecimal amount, BigDecimal taxAmount)
      throws SQLException {
    long invoiceId = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE invoice_application SET status = 'ISSUED', version = version + 1 "
                + "WHERE tenant_id = ? AND id = ? AND status = 'SUBMITTED' AND version = ?")) {
          ps.setLong(1, tenantId);
          ps.setLong(2, applicationId);
          ps.setInt(3, expectedAppVersion);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO invoice (id, tenant_id, invoice_no, application_id, provider, invoice_type, "
                + "blue_or_red, amount, tax_amount, status, issued_at, version, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, 'BLUE', ?, ?, 'ISSUED', ?, 0, ?, ?)")) {
          ps.setLong(1, invoiceId);
          ps.setLong(2, tenantId);
          ps.setString(3, invoiceNo);
          ps.setLong(4, applicationId);
          ps.setString(5, provider);
          ps.setString(6, invoiceType);
          ps.setBigDecimal(7, amount);
          ps.setBigDecimal(8, taxAmount);
          ps.setTimestamp(9, Timestamp.from(now));
          ps.setTimestamp(10, Timestamp.from(now));
          ps.setTimestamp(11, Timestamp.from(now));
          ps.executeUpdate();
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, 0L, "INVOICE", invoiceId, "INVOICE_ISSUED",
              null,
              "{\"invoiceNo\":\"" + safeJson(invoiceNo) + "\",\"applicationId\":" + applicationId
                  + ",\"amount\":\"" + amount.toPlainString() + "\",\"taxAmount\":\"" + taxAmount.toPlainString() + "\"}",
              null, null, now));
        }
        conn.commit();
        committed = true;
        return invoiceId;
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public long redFlushInvoice(long tenantId, long originalInvoiceId, int expectedVersion, String redInvoiceNo)
      throws SQLException {
    long redId = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE invoice SET status = 'RED_FLUSHED', version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status = 'ISSUED' AND blue_or_red = 'BLUE' AND version = ?")) {
          ps.setTimestamp(1, Timestamp.from(now));
          ps.setLong(2, tenantId);
          ps.setLong(3, originalInvoiceId);
          ps.setInt(4, expectedVersion);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO invoice_relation (id, tenant_id, source_invoice_id, target_invoice_id, relation_type) "
                + "VALUES (?, ?, ?, ?, 'RED_FLUSH')")) {
          ps.setLong(1, idGenerator.getAsLong());
          ps.setLong(2, tenantId);
          ps.setLong(3, originalInvoiceId);
          ps.setLong(4, redId);
          ps.executeUpdate();
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, 0L, "INVOICE", originalInvoiceId, "INVOICE_RED_FLUSHED",
              "{\"status\":\"ISSUED\",\"version\":" + expectedVersion + "}",
              "{\"status\":\"RED_FLUSHED\",\"redInvoiceId\":" + redId
                  + ",\"redInvoiceNo\":\"" + safeJson(redInvoiceNo) + "\"}",
              null, null, now));
        }
        conn.commit();
        committed = true;
        return redId;
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public String findInvoiceStatus(long tenantId, long invoiceId) throws SQLException {
    StringBuilder sql = new StringBuilder("SELECT status FROM invoice WHERE tenant_id = ? AND id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    params.add(invoiceId);
    appendDataScope(sql, params, tenantId, "created_by");
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getString("status") : null;
      }
    }
  }

  public Map<String, Object> submitApplication(long tenantId, long applicationId, long operatorId, Integer expectedVersion)
      throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      String status = null;
      int version = 0;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT status, version FROM invoice_application WHERE tenant_id = ? AND id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, applicationId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(INVOICE_NOT_FOUND);
          }
          status = rs.getString("status");
          version = rs.getInt("version");
        }
      }
      if ("SUBMITTED".equals(status)) {
        return java.util.Map.of("applicationId", applicationId, "status", "SUBMITTED", "version", version);
      }
      if (!"DRAFT".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      int matchVersion = expectedVersion != null ? expectedVersion : version;
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE invoice_application SET status = 'SUBMITTED', submitted_by = ?, submitted_at = ?, "
              + "version = version + 1 WHERE tenant_id = ? AND id = ? AND status = 'DRAFT' AND version = ?")) {
        upd.setLong(1, operatorId);
        upd.setTimestamp(2, Timestamp.from(now));
        upd.setLong(3, tenantId);
        upd.setLong(4, applicationId);
        upd.setInt(5, matchVersion);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return java.util.Map.of("applicationId", applicationId, "status", "SUBMITTED", "version", matchVersion + 1);
    }
  }

  public DeliveryInstructionView createEmailDelivery(
      long tenantId, long invoiceId, List<EmailRecipientCmd> recipients,
      String templateCode, Long parentInstructionId, long requestedBy) throws SQLException {
    if (recipients == null || recipients.isEmpty()) {
      throw new IllegalArgumentException("recipients must not be empty");
    }
    Instant now = clock.instant();
    long instructionId = idGenerator.getAsLong();
    String resolvedTemplate = (templateCode == null || templateCode.isBlank()) ? "INVOICE_EMAIL_DEFAULT" : templateCode.trim();
    String recipientHash = sha256Hex(recipients.stream()
        .map(r -> (r.type() == null ? "TO" : r.type().trim().toUpperCase()) + ":" + r.email().trim().toLowerCase())
        .sorted()
        .collect(Collectors.joining(",")));

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        long applicationId;
        String invoiceNo;
        StringBuilder selSql = new StringBuilder(
            "SELECT application_id, invoice_no FROM invoice WHERE tenant_id = ? AND id = ?");
        List<Object> selParams = new ArrayList<>();
        selParams.add(tenantId);
        selParams.add(invoiceId);
        appendDataScope(selSql, selParams, tenantId, "created_by");
        try (PreparedStatement sel = conn.prepareStatement(selSql.toString())) {
          for (int i = 0; i < selParams.size(); i++) {
            sel.setObject(i + 1, selParams.get(i));
          }
          try (ResultSet rs = sel.executeQuery()) {
            if (!rs.next()) {
              throw new BusinessException(INVOICE_NOT_FOUND);
            }
            applicationId = rs.getLong("application_id");
            invoiceNo = rs.getString("invoice_no");
          }
        }
        String deliveryType = parentInstructionId != null ? "MANUAL_RESEND" : "MANUAL_SEND";
        try (PreparedStatement ins = conn.prepareStatement(
            "INSERT INTO invoice_delivery_instruction (id, tenant_id, invoice_id, application_id, delivery_type, "
                + "source, parent_instruction_id, template_code, subject_snapshot, recipient_set_hash, "
                + "dedup_key, status, requested_by, requested_at, version, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, 'ADMIN_CONSOLE', ?, ?, ?, ?, NULL, 'PENDING', ?, ?, 0, ?, ?)")) {
          ins.setLong(1, instructionId);
          ins.setLong(2, tenantId);
          ins.setLong(3, invoiceId);
          ins.setLong(4, applicationId);
          ins.setString(5, deliveryType);
          if (parentInstructionId == null) {
            ins.setNull(6, Types.BIGINT);
          } else {
            ins.setLong(6, parentInstructionId);
          }
          ins.setString(7, resolvedTemplate);
          ins.setString(8, "Invoice " + invoiceNo);
          ins.setString(9, recipientHash);
          ins.setLong(10, requestedBy);
          ins.setTimestamp(11, Timestamp.from(now));
          ins.setTimestamp(12, Timestamp.from(now));
          ins.setTimestamp(13, Timestamp.from(now));
          ins.executeUpdate();
        }
        for (EmailRecipientCmd rec : recipients) {
          try (PreparedStatement rps = conn.prepareStatement(
              "INSERT INTO invoice_delivery_recipient (id, tenant_id, instruction_id, recipient_type, "
                  + "email_ciphertext, email_hash, display_name, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            rps.setLong(1, idGenerator.getAsLong());
            rps.setLong(2, tenantId);
            rps.setLong(3, instructionId);
            rps.setString(4, rec.type() == null ? "TO" : rec.type().trim().toUpperCase());
            rps.setString(5, rec.email().trim());
            rps.setString(6, sha256Hex(rec.email().trim().toLowerCase()));
            rps.setString(7, rec.displayName());
            rps.setTimestamp(8, Timestamp.from(now));
            rps.executeUpdate();
          }
        }
        conn.commit();
        committed = true;
        return new DeliveryInstructionView(
            instructionId, tenantId, invoiceId, applicationId, deliveryType,
            "ADMIN_CONSOLE", resolvedTemplate, "PENDING", now, null, 0);
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public List<DeliveryInstructionView> listEmailDeliveries(long tenantId, long invoiceId) throws SQLException {
    List<DeliveryInstructionView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, invoice_id, application_id, delivery_type, source, template_code, "
                 + "status, requested_at, sent_at, version FROM invoice_delivery_instruction "
                 + "WHERE tenant_id = ? AND invoice_id = ? ORDER BY id DESC")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, invoiceId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Timestamp sentAt = rs.getTimestamp("sent_at");
          list.add(new DeliveryInstructionView(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("invoice_id"),
              rs.getLong("application_id"), rs.getString("delivery_type"), rs.getString("source"),
              rs.getString("template_code"), rs.getString("status"),
              rs.getTimestamp("requested_at").toInstant(),
              sentAt == null ? null : sentAt.toInstant(), rs.getInt("version")));
        }
      }
    }
    return list;
  }

  public DeliveryInstructionDetail getDeliveryInstruction(long tenantId, long instructionId) throws SQLException {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    try (Connection conn = dataSource.getConnection()) {
      String sql = "SELECT d.id, d.tenant_id, d.invoice_id, d.application_id, d.delivery_type, d.source, "
          + "d.template_code, d.status, d.requested_at, d.sent_at, d.version, "
          + "i.invoice_no, i.pdf_file_id, i.ofd_file_id "
          + "FROM invoice_delivery_instruction d JOIN invoice i ON d.invoice_id = i.id AND d.tenant_id = i.tenant_id "
          + "WHERE d.tenant_id = ? AND d.id = ?";
      DeliveryInstructionView view = null;
      String invoiceNo = null;
      Long pdfFileId = null;
      Long ofdFileId = null;
      long resolvedTenantId = tenantId;
      try (PreparedStatement ps = conn.prepareStatement(sql)) {
        ps.setLong(1, tenantId);
        ps.setLong(2, instructionId);
        try (ResultSet rs = ps.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(INVOICE_NOT_FOUND);
          }
          resolvedTenantId = rs.getLong("tenant_id");
          Timestamp sentAt = rs.getTimestamp("sent_at");
          view = new DeliveryInstructionView(
              rs.getLong("id"), resolvedTenantId, rs.getLong("invoice_id"),
              rs.getLong("application_id"), rs.getString("delivery_type"), rs.getString("source"),
              rs.getString("template_code"), rs.getString("status"),
              rs.getTimestamp("requested_at").toInstant(),
              sentAt == null ? null : sentAt.toInstant(), rs.getInt("version"));
          invoiceNo = rs.getString("invoice_no");
          long pId = rs.getLong("pdf_file_id");
          pdfFileId = rs.wasNull() ? null : pId;
          long oId = rs.getLong("ofd_file_id");
          ofdFileId = rs.wasNull() ? null : oId;
        }
      }

      List<EmailRecipientCmd> recipients = new ArrayList<>();
      try (PreparedStatement rps = conn.prepareStatement(
          "SELECT recipient_type, email_ciphertext, display_name FROM invoice_delivery_recipient "
              + "WHERE tenant_id = ? AND instruction_id = ? ORDER BY id")) {
        rps.setLong(1, resolvedTenantId);
        rps.setLong(2, instructionId);
        try (ResultSet rs = rps.executeQuery()) {
          while (rs.next()) {
            recipients.add(new EmailRecipientCmd(
                rs.getString("recipient_type"),
                rs.getString("email_ciphertext"),
                rs.getString("display_name")));
          }
        }
      }
      return new DeliveryInstructionDetail(view, invoiceNo, pdfFileId, ofdFileId, recipients);
    }
  }

  /** Reconciles {@code UNKNOWN} invoice issue applications outside DB TX; never fabricates {@code ISSUED}. */
  public int reconcileUnknownInvoices(InvoiceProviderQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<Object[]> rows = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT tenant_id, id, invoice_type, requested_amount, provider_request_no, version "
                 + "FROM invoice_application WHERE status = 'UNKNOWN' ORDER BY id ASC LIMIT ?")) {
      ps.setInt(1, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          rows.add(new Object[]{
              rs.getLong(1), rs.getLong(2), rs.getString(3),
              rs.getBigDecimal(4), rs.getString(5), rs.getInt(6)
          });
        }
      }
    }
    int resolved = 0;
    Instant now = clock.instant();
    for (Object[] r : rows) {
      long tenantId = (long) r[0];
      long appId = (long) r[1];
      String invoiceType = (String) r[2];
      BigDecimal requestedAmount = (BigDecimal) r[3];
      String reqNo = (String) r[4];
      int version = (int) r[5];
      InvoiceProviderQueryPort.InvoiceQueryOutcome outcome = port.queryInvoiceIssue(tenantId, reqNo);
      if (outcome == null || outcome.status() == null) {
        continue;
      }
      String norm = outcome.status().trim().toUpperCase();
      if (!"ISSUED".equals(norm) && !"FAILED".equals(norm) && !"REJECTED".equals(norm)) {
        continue;
      }
      if ("ISSUED".equals(norm) && (outcome.invoiceNo() == null || outcome.invoiceNo().isBlank())) {
        continue;
      }
      try (Connection conn = dataSource.getConnection()) {
        boolean prev = conn.getAutoCommit();
        conn.setAutoCommit(false);
        boolean committed = false;
        boolean rolledBack = false;
        try {
          int updated;
          try (PreparedStatement upd = conn.prepareStatement(
              "UPDATE invoice_application SET status = ?, version = version + 1 "
                  + "WHERE tenant_id = ? AND id = ? AND status = 'UNKNOWN' AND version = ?")) {
            upd.setString(1, norm);
            upd.setLong(2, tenantId);
            upd.setLong(3, appId);
            upd.setInt(4, version);
            updated = upd.executeUpdate();
          }
          if (updated == 1) {
            if ("ISSUED".equals(norm)) {
              long invoiceId = idGenerator.getAsLong();
              BigDecimal amt = outcome.amount() != null ? outcome.amount() : requestedAmount;
              BigDecimal taxAmt = outcome.taxAmount() != null ? outcome.taxAmount() : BigDecimal.ZERO;
              String provider = (outcome.provider() == null || outcome.provider().isBlank()) ? "UNKNOWN" : outcome.provider().trim();
              try (PreparedStatement ins = conn.prepareStatement(
                  "INSERT INTO invoice (id, tenant_id, invoice_no, application_id, provider, invoice_type, "
                      + "blue_or_red, amount, tax_amount, status, issued_at, version, created_at, updated_at) "
                      + "VALUES (?, ?, ?, ?, ?, ?, 'BLUE', ?, ?, 'ISSUED', ?, 0, ?, ?)")) {
                ins.setLong(1, invoiceId);
                ins.setLong(2, tenantId);
                ins.setString(3, outcome.invoiceNo().trim());
                ins.setLong(4, appId);
                ins.setString(5, provider);
                ins.setString(6, invoiceType);
                ins.setBigDecimal(7, amt);
                ins.setBigDecimal(8, taxAmt);
                ins.setTimestamp(9, Timestamp.from(now));
                ins.setTimestamp(10, Timestamp.from(now));
                ins.setTimestamp(11, Timestamp.from(now));
                ins.executeUpdate();
              }
              if (auditLogWriter != null) {
                auditLogWriter.append(conn, AuditLogEntry.simple(
                    tenantId, 0L, "INVOICE", invoiceId, "INVOICE_ISSUED_RECONCILED",
                    "{\"appStatus\":\"UNKNOWN\"}",
                    "{\"invoiceNo\":\"" + safeJson(outcome.invoiceNo().trim()) + "\",\"applicationId\":" + appId + "}",
                    null, null, now));
              }
            } else if (auditLogWriter != null) {
              auditLogWriter.append(conn, AuditLogEntry.simple(
                  tenantId, 0L, "INVOICE_APP", appId, "INVOICE_APP_" + norm,
                  "{\"status\":\"UNKNOWN\"}", "{\"status\":\"" + norm + "\"}", null, null, now));
            }
            conn.commit();
            committed = true;
            resolved++;
          } else {
            conn.rollback();
            rolledBack = true;
          }
        } catch (SQLException | RuntimeException | Error ex) {
          if (!rolledBack) {
            try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
          }
          throw ex;
        } finally {
          if (committed || rolledBack) {
            try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
          }
        }
      }
    }
    return resolved;
  }

  /** Reconciles {@code UNKNOWN} red-flush applications outside DB TX via conditional CAS. */
  public int reconcileUnknownRedFlushes(InvoiceProviderQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<Object[]> rows = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT tenant_id, id, original_invoice_id, provider_request_no "
                 + "FROM invoice_red_flush_application WHERE status = 'UNKNOWN' ORDER BY id ASC LIMIT ?")) {
      ps.setInt(1, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          rows.add(new Object[]{rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4)});
        }
      }
    }
    int resolved = 0;
    Instant now = clock.instant();
    for (Object[] r : rows) {
      long tenantId = (long) r[0];
      long redAppId = (long) r[1];
      long originalInvoiceId = (long) r[2];
      String reqNo = (String) r[3];
      InvoiceProviderQueryPort.InvoiceQueryOutcome outcome = port.queryRedFlush(tenantId, reqNo);
      if (outcome == null || outcome.status() == null) {
        continue;
      }
      String norm = outcome.status().trim().toUpperCase();
      boolean succeeded = "SUCCEEDED".equals(norm) || "ISSUED".equals(norm) || "RED_FLUSHED".equals(norm);
      if (!succeeded && !"FAILED".equals(norm) && !"REJECTED".equals(norm)) {
        continue;
      }
      String targetStatus = succeeded ? "SUCCEEDED" : norm;
      try (Connection conn = dataSource.getConnection()) {
        boolean prev = conn.getAutoCommit();
        conn.setAutoCommit(false);
        boolean committed = false;
        boolean rolledBack = false;
        try {
          int updated;
          try (PreparedStatement upd = conn.prepareStatement(
              "UPDATE invoice_red_flush_application SET status = ? "
                  + "WHERE tenant_id = ? AND id = ? AND status = 'UNKNOWN'")) {
            upd.setString(1, targetStatus);
            upd.setLong(2, tenantId);
            upd.setLong(3, redAppId);
            updated = upd.executeUpdate();
          }
          if (updated == 1) {
            if (succeeded) {
              long redId = idGenerator.getAsLong();
              try (PreparedStatement invUpd = conn.prepareStatement(
                  "UPDATE invoice SET status = 'RED_FLUSHED', version = version + 1, updated_at = ? "
                      + "WHERE tenant_id = ? AND id = ? AND status = 'ISSUED' AND blue_or_red = 'BLUE'")) {
                invUpd.setTimestamp(1, Timestamp.from(now));
                invUpd.setLong(2, tenantId);
                invUpd.setLong(3, originalInvoiceId);
                invUpd.executeUpdate();
              }
              try (PreparedStatement rel = conn.prepareStatement(
                  "INSERT INTO invoice_relation (id, tenant_id, source_invoice_id, target_invoice_id, relation_type) "
                      + "VALUES (?, ?, ?, ?, 'RED_FLUSH')")) {
                rel.setLong(1, idGenerator.getAsLong());
                rel.setLong(2, tenantId);
                rel.setLong(3, originalInvoiceId);
                rel.setLong(4, redId);
                rel.executeUpdate();
              }
              if (auditLogWriter != null) {
                auditLogWriter.append(conn, AuditLogEntry.simple(
                    tenantId, 0L, "INVOICE", originalInvoiceId, "INVOICE_RED_FLUSH_RECONCILED",
                    "{\"redAppStatus\":\"UNKNOWN\"}",
                    "{\"redAppId\":" + redAppId + ",\"redInvoiceId\":" + redId + ",\"status\":\"RED_FLUSHED\"}",
                    null, null, now));
              }
            } else if (auditLogWriter != null) {
              auditLogWriter.append(conn, AuditLogEntry.simple(
                  tenantId, 0L, "INVOICE_RED_APP", redAppId, "INVOICE_RED_APP_" + norm,
                  "{\"status\":\"UNKNOWN\"}", "{\"status\":\"" + norm + "\"}", null, null, now));
            }
            conn.commit();
            committed = true;
            resolved++;
          } else {
            conn.rollback();
            rolledBack = true;
          }
        } catch (SQLException | RuntimeException | Error ex) {
          if (!rolledBack) {
            try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
          }
          throw ex;
        } finally {
          if (committed || rolledBack) {
            try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
          }
        }
      }
    }
    return resolved;
  }

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static void appendDataScope(StringBuilder sql, List<Object> params, long tenantId, String ownerColumn) {
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds != null && ds.tenantId() == tenantId) {
      DataScopeSqlBuilder.SqlPredicate pred =
          DataScopeSqlBuilder.buildScopedPredicate(ds, null, null, ownerColumn, List.of(), List.of());
      sql.append(" AND ").append(pred.sql());
      params.addAll(pred.params());
    }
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
