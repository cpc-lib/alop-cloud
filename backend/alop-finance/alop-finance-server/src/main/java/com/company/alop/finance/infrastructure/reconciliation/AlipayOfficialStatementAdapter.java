package com.company.alop.finance.infrastructure.reconciliation;

import com.company.alop.finance.application.service.ReconciliationCenterService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Alipay official T+1 statement download adapter enforcing TENANT_DIRECT credential_ref isolation.
 */
public class AlipayOfficialStatementAdapter implements ChannelStatementDownloadPort {

  private static final ErrorDefinition CREDENTIAL_MISSING =
      new ErrorDefinition("ALIPAY_STATEMENT_CREDENTIAL_MISSING", 503, false,
          "Alipay TENANT_DIRECT credential_ref is required for statement download");
  private static final DateTimeFormatter ALI_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

  @FunctionalInterface
  public interface AlipayStatementFetcher {
    String fetchRawCsv(ChannelCredentialBinding binding, LocalDate statementDate);
  }

  private final AlipayStatementFetcher fetcher;

  public AlipayOfficialStatementAdapter(AlipayStatementFetcher fetcher) {
    this.fetcher = Objects.requireNonNull(fetcher, "fetcher must not be null");
  }

  public static AlipayOfficialStatementAdapter failClosedUnconfigured() {
    return new AlipayOfficialStatementAdapter((binding, date) -> {
      throw new BusinessException(new ErrorDefinition(
          "ALIPAY_STATEMENT_CLIENT_NOT_CONFIGURED", 503, false,
          "Alipay official statement API transport is not configured for tenant " + binding.tenantId()));
    });
  }

  @Override
  public String channel() {
    return "ALIPAY";
  }

  @Override
  public DownloadedStatement download(ChannelCredentialBinding binding, LocalDate statementDate) {
    Objects.requireNonNull(binding, "binding must not be null");
    Objects.requireNonNull(statementDate, "statementDate must not be null");
    if ("TENANT_DIRECT".equalsIgnoreCase(binding.merchantMode())
        && (binding.credentialRef() == null || binding.credentialRef().isBlank())) {
      throw new BusinessException(CREDENTIAL_MISSING);
    }
    if (binding.merchantId() == null || binding.merchantId().isBlank()) {
      throw new IllegalArgumentException("merchantId is required");
    }
    String rawCsv = fetcher.fetchRawCsv(binding, statementDate);
    if (rawCsv == null || rawCsv.isBlank()) {
      throw new IllegalStateException("Alipay returned empty statement payload");
    }
    String hash = WechatOfficialStatementAdapter.sha256Hex(rawCsv);
    List<ReconciliationCenterService.StatementItemInput> items = parseAlipayCsv(rawCsv, statementDate);
    String sourceRef = "alipay://" + binding.merchantId() + "/" + statementDate;
    return new DownloadedStatement("ALIPAY", statementDate, rawCsv, hash, sourceRef, items);
  }

  /**
   * Parses simplified official Alipay bill CSV:
   * tradeNo,merchantOrderNo,tradeType,finishTime,amount,status
   */
  public static List<ReconciliationCenterService.StatementItemInput> parseAlipayCsv(
      String rawCsv, LocalDate fallbackDate) {
    String[] lines = rawCsv.split("\\r?\\n");
    List<ReconciliationCenterService.StatementItemInput> items = new ArrayList<>();
    for (String raw : lines) {
      String line = raw.trim();
      if (line.isEmpty() || line.startsWith("#") || line.startsWith("支付宝交易号")) {
        continue;
      }
      String[] cols = line.split(",");
      if (cols.length < 6) {
        continue;
      }
      String tradeNo = cols[0].trim();
      String merchantOrderNo = cols[1].trim();
      String tradeType = cols[2].trim().toUpperCase();
      String timeRaw = cols[3].trim();
      BigDecimal amount = new BigDecimal(cols[4].trim());
      String status = cols[5].trim().toUpperCase();
      if ("TRADE_SUCCESS".equals(status) || "SUCCESS".equals(status)) {
        status = "SUCCEEDED";
      }
      LocalDateTime occurredAt;
      try {
        occurredAt = LocalDateTime.parse(timeRaw, ALI_TIME_FMT);
      } catch (RuntimeException ex) {
        occurredAt = fallbackDate.atTime(12, 0);
      }
      items.add(new ReconciliationCenterService.StatementItemInput(
          tradeNo, merchantOrderNo, tradeType.isEmpty() ? "PAYMENT" : tradeType,
          amount, "CNY", status, occurredAt));
    }
    return items;
  }
}
