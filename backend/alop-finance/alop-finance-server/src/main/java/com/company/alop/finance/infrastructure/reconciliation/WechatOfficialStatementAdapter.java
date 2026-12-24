package com.company.alop.finance.infrastructure.reconciliation;

import com.company.alop.finance.application.service.ReconciliationCenterService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * WeChat Pay official T+1 statement download adapter enforcing TENANT_DIRECT credential_ref isolation.
 * Parses official backtick-prefixed CSV rows without storing plaintext merchant secrets.
 */
public class WechatOfficialStatementAdapter implements ChannelStatementDownloadPort {

  private static final ErrorDefinition CREDENTIAL_MISSING =
      new ErrorDefinition("WECHAT_STATEMENT_CREDENTIAL_MISSING", 503, false,
          "WeChat TENANT_DIRECT credential_ref is required for statement download");
  private static final DateTimeFormatter WX_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

  @FunctionalInterface
  public interface WechatStatementFetcher {
    String fetchRawCsv(ChannelCredentialBinding binding, LocalDate statementDate);
  }

  private final WechatStatementFetcher fetcher;

  public WechatOfficialStatementAdapter(WechatStatementFetcher fetcher) {
    this.fetcher = Objects.requireNonNull(fetcher, "fetcher must not be null");
  }

  public static WechatOfficialStatementAdapter failClosedUnconfigured() {
    return new WechatOfficialStatementAdapter((binding, date) -> {
      throw new BusinessException(new ErrorDefinition(
          "WECHAT_STATEMENT_CLIENT_NOT_CONFIGURED", 503, false,
          "WeChat official statement API transport is not configured for tenant " + binding.tenantId()));
    });
  }

  @Override
  public String channel() {
    return "WECHAT";
  }

  @Override
  public DownloadedStatement download(ChannelCredentialBinding binding, LocalDate statementDate) {
    validateBinding(binding, statementDate);
    String rawCsv = fetcher.fetchRawCsv(binding, statementDate);
    if (rawCsv == null || rawCsv.isBlank()) {
      throw new IllegalStateException("WeChat returned empty statement payload");
    }
    String hash = sha256Hex(rawCsv);
    List<ReconciliationCenterService.StatementItemInput> items = parseWechatCsv(rawCsv, statementDate);
    String sourceRef = "wechat://" + binding.merchantId() + "/" + statementDate;
    return new DownloadedStatement("WECHAT", statementDate, rawCsv, hash, sourceRef, items);
  }

  static void validateBinding(ChannelCredentialBinding binding, LocalDate statementDate) {
    Objects.requireNonNull(binding, "binding must not be null");
    Objects.requireNonNull(statementDate, "statementDate must not be null");
    if ("TENANT_DIRECT".equalsIgnoreCase(binding.merchantMode())
        && (binding.credentialRef() == null || binding.credentialRef().isBlank())) {
      throw new BusinessException(CREDENTIAL_MISSING);
    }
    if (binding.merchantId() == null || binding.merchantId().isBlank()) {
      throw new IllegalArgumentException("merchantId is required");
    }
  }

  /**
   * Parses simplified official WeChat trade bill CSV:
   * header line followed by rows formatted as:
   * `tradeTime,`mchId,`transactionId,`outTradeNo,`tradeStatus,`totalAmount
   */
  public static List<ReconciliationCenterService.StatementItemInput> parseWechatCsv(
      String rawCsv, LocalDate fallbackDate) {
    String[] lines = rawCsv.split("\\r?\\n");
    List<ReconciliationCenterService.StatementItemInput> items = new ArrayList<>();
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i].trim();
      if (line.isEmpty() || line.startsWith("交易时间") || line.startsWith("总交易单数") || line.startsWith("`总")) {
        continue;
      }
      String[] cols = line.split(",");
      if (cols.length < 6) {
        continue;
      }
      String timeRaw = stripTick(cols[0]);
      String tradeNo = stripTick(cols[2]);
      String merchantOrderNo = stripTick(cols[3]);
      String status = normalizeStatus(stripTick(cols[4]));
      BigDecimal amount = new BigDecimal(stripTick(cols[5]));
      if (tradeNo.isBlank()) {
        continue;
      }
      LocalDateTime occurredAt = parseTime(timeRaw, fallbackDate);
      items.add(new ReconciliationCenterService.StatementItemInput(
          tradeNo, merchantOrderNo, "PAYMENT", amount, "CNY", status, occurredAt));
    }
    return items;
  }

  private static String stripTick(String raw) {
    String trimmed = raw.trim();
    return trimmed.startsWith("`") ? trimmed.substring(1).trim() : trimmed;
  }

  private static String normalizeStatus(String raw) {
    if ("SUCCESS".equalsIgnoreCase(raw) || "SUCCEEDED".equalsIgnoreCase(raw)) {
      return "SUCCEEDED";
    }
    if ("REFUND".equalsIgnoreCase(raw)) {
      return "REFUNDED";
    }
    return raw.toUpperCase();
  }

  private static LocalDateTime parseTime(String raw, LocalDate fallbackDate) {
    try {
      return LocalDateTime.parse(raw, WX_TIME_FMT);
    } catch (RuntimeException ex) {
      return fallbackDate.atTime(12, 0);
    }
  }

  static String sha256Hex(String content) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] digest = md.digest(content.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }
}
